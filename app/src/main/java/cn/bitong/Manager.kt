package cn.bitong

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import java.time.LocalDate
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

const val VERSION = "2.0.0"

@Composable
fun Secret(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= 128) change(it) }, Modifier.fillMaxWidth(),
        label = { Text(label, maxLines = 1) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
}

@Composable
fun Manager(plans: List<Plan>, today: LocalDate, close: () -> Unit, create: () -> Unit,
            apply: (List<Plan>, String?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var imported by remember { mutableStateOf<List<Plan>?>(null) }
    var sealed by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableIntStateOf(-1) }
    var continuing by remember { mutableIntStateOf(-1) }
    var exporting by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var csvPlan by remember { mutableIntStateOf(-1) }
    var working by remember { mutableStateOf(false) }
    fun notify(message: String) = Toast.makeText(context,message,Toast.LENGTH_LONG).show()

    val export = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        val secret = password
        password = ""
        if (uri != null) scope.launch {
            working = true
            try {
                withContext(Dispatchers.IO) {
                    val plain = encode(plans)
                    val text = if (secret.isEmpty()) plain else Vault.seal(plain, secret.toCharArray())
                    requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use {
                        it.write(text.encodeToByteArray())
                    }
                }
                notify("已${if (secret.isEmpty()) "" else "加密"}导出 ${plans.size} 个计划")
            } catch (_: Exception) { notify("无法导出，请检查文件位置和可用空间。") }
            working = false
        }
    }
    val table = rememberLauncherForActivityResult(CreateDocument("text/csv")) { uri ->
        val p = plans.getOrNull(csvPlan)
        csvPlan = -1
        if (uri != null && p != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use {
                        it.write(csv(p).encodeToByteArray())
                    }
                }
                notify("已导出「${p.name}」的 CSV 表格")
            } catch (_: Exception) { notify("无法导出，请检查文件位置和可用空间。") }
        }
    }
    val restore = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openInputStream(uri)).use { stream ->
                        val result = ByteArrayOutputStream()
                        val bytes = ByteArray(8192)
                        while (true) {
                            val n = stream.read(bytes)
                            if (n == -1) break
                            require(result.size() + n <= 16 * 1024 * 1024)
                            result.write(bytes,0,n)
                        }
                        result.toByteArray().decodeToString()
                    }
                }
                if (Vault.sealed(raw)) sealed = raw
                else imported = withContext(Dispatchers.Default) { decode(raw).also { require(it.isNotEmpty()) } }
            } catch (_: Exception) { notify("无法读取，请选择 16 MB 内有效的币通备份。") }
        }
    }

    Editor("计划与备份",close,{ Primary("新建计划",action = create) }) {
        val active = plans.withIndex().filter { !it.value.archived }
        val archived = plans.withIndex().filter { it.value.archived }
        if (active.isNotEmpty()) Panel {
            Head("切换计划")
            active.forEach { (i, p) -> PlanRow(p, i == 0, today,
                select = { if (i == 0) close() else apply(listOf(p) + plans.filterIndexed { j,_ -> j != i }, null) },
                archive = { apply(plans.mapIndexed { j, x -> if (j == i) x.copy(archived = true) else x }, "已归档「${p.name}」") },
                proceed = { continuing = i },
                table = { csvPlan = i; table.launch("BiTong-${p.name}-${today}.csv") },
                delete = { deleting = i }) }
        }
        if (archived.isNotEmpty()) Panel {
            Head("已归档")
            Caption("归档的计划保留全部记录，不出现在切换列表中。轻触即可恢复为当前计划。")
            archived.forEach { (i, p) -> PlanRow(p, false, today,
                select = { apply(listOf(p.copy(archived = false)) + plans.filterIndexed { j,_ -> j != i }, null) },
                archive = null, proceed = null,
                table = { csvPlan = i; table.launch("BiTong-${p.name}-${today}.csv") },
                delete = { deleting = i }) }
        }
        Panel {
            Head("本地备份")
            Caption("卸载会清除应用数据。备份包含所有计划、逐笔交易与备注；建议设置密码加密，OKX 凭据不会写入备份。")
            if (plans.isNotEmpty()) OutlinedButton({ exporting = true },Modifier.fillMaxWidth(), enabled = !working) {
                Text(if (working) "正在加密导出…" else "导出全部计划")
            }
            OutlinedButton({ restore.launch(arrayOf("*/*")) },Modifier.fillMaxWidth()) { Text("导入本地备份") }
        }
        Caption("币通  $VERSION  ·  数据只保存在本机，仅在连接 OKX 只读 API 后联网读取余额")
    }
    if (exporting) ExportDialog({ exporting = false }) { secret ->
        exporting = false
        password = secret
        export.launch("BiTong-${today}.json")
    }
    sealed?.let { raw ->
        UnlockDialog({ sealed = null }) { secret, done ->
            scope.launch {
                try {
                    val list = withContext(Dispatchers.Default) {
                        decode(Vault.open(raw, secret.toCharArray())).also { require(it.isNotEmpty()) }
                    }
                    sealed = null
                    imported = list
                } catch (_: Exception) {
                    notify("密码不正确，或文件已损坏。")
                }
                done()
            }
        }
    }
    imported?.let { data ->
        Confirm("导入 ${data.size} 个计划？","将作为新计划添加，保留现有数据。重复导入会产生副本。",{ imported = null }) {
            apply(data + plans, null)
        }
    }
    if (deleting in plans.indices) Confirm("删除「${plans[deleting].name}」？","计划与全部结算记录将被删除，可在提示条中撤销。",{ deleting = -1 }) {
        val name = plans[deleting].name
        apply(plans.filterIndexed { i,_ -> i != deleting }, "已删除「$name」")
    }
    if (continuing in plans.indices) {
        val p = plans[continuing]
        val r = remember(p) { p.report() }
        if (r.balance.active <= zero) {
            LaunchedEffect(Unit) { notify("在投余额为 0，无法另开计划。"); continuing = -1 }
        } else Confirm("以当前余额开新计划？",
            "新计划以在投余额 ${r.balance.active.fmt()} ${p.unit} 为本金、从今天开始，沿用原有设置。原计划将归档，记录完整保留。",
            { continuing = -1 }) {
            val i = continuing
            apply(listOf(p.continuation(r.balance, today)) +
                plans.mapIndexed { j, x -> if (j == i) x.copy(archived = true) else x }, null)
        }
    }
}

@Composable
private fun PlanRow(p: Plan, current: Boolean, today: LocalDate, select: () -> Unit, archive: (() -> Unit)?,
                    proceed: (() -> Unit)?, table: () -> Unit, delete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(onClick = select).padding(vertical = 6.dp)) {
            Text(p.name,color = if (current) accent else colors.onSurface,fontWeight = FontWeight.Medium)
            Caption("${p.start} · 已结算 ${p.entries.size} 期 · ${p.unit}")
        }
        if (current) Chip("当前")
        Box {
            IconButton({ menu = true }) { Icon(Icons.Outlined.MoreVert,"${p.name}的更多操作",tint = muted) }
            DropdownMenu(menu, { menu = false }) {
                if (proceed != null && p.entries.isNotEmpty())
                    DropdownMenuItem({ Text("以当前余额开新计划") }, { menu = false; proceed() })
                if (archive != null) DropdownMenuItem({ Text("归档") }, { menu = false; archive() })
                DropdownMenuItem({ Text("导出 CSV 表格") }, { menu = false; table() })
                DropdownMenuItem({ Text("删除", color = colors.error) }, { menu = false; delete() })
            }
        }
    }
}

@Composable
private fun ExportDialog(close: () -> Unit, confirm: (String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val error = when {
        first.isEmpty() -> null
        first.length < 6 -> "密码至少 6 位"
        second.isNotEmpty() && first != second -> "两次输入的密码不一致"
        else -> null
    }
    val ready = first.isEmpty() || (error == null && first == second)
    AlertDialog(onDismissRequest = close, title = { Head("导出全部计划") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Caption("设置密码后备份会以 AES-256 加密，忘记密码将无法恢复。留空则导出明文 JSON。")
                Secret("备份密码（可选）", first) { first = it }
                if (first.isNotEmpty()) Secret("再次输入密码", second) { second = it }
                error?.let { Caption(it, colors.error) }
            }
        },
        confirmButton = { TextButton({ confirm(first) }, enabled = ready) { Text(if (first.isEmpty()) "明文导出" else "加密导出") } },
        dismissButton = { TextButton(close) { Text("取消") } })
}

@Composable
private fun UnlockDialog(close: () -> Unit, open: (String, () -> Unit) -> Unit) {
    var secret by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = close, title = { Head("加密备份") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Caption("请输入导出时设置的备份密码。")
                Secret("备份密码", secret) { secret = it }
            }
        },
        confirmButton = {
            TextButton({ busy = true; open(secret) { busy = false } }, enabled = secret.isNotEmpty() && !busy) {
                Text(if (busy) "正在解密…" else "解密")
            }
        },
        dismissButton = { TextButton(close) { Text("取消") } })
}
