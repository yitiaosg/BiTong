package cn.bitong

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

@Composable
fun Manager(plans: List<Plan>, close: () -> Unit, create: () -> Unit, apply: (List<Plan>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var imported by remember { mutableStateOf<List<Plan>?>(null) }
    var deleting by remember { mutableIntStateOf(-1) }
    fun notify(message: String) = Toast.makeText(context,message,Toast.LENGTH_LONG).show()
    val export = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use {
                        it.write(encode(plans).encodeToByteArray())
                    }
                }
                notify("已导出 ${plans.size} 个计划")
            } catch (_: Exception) { notify("无法导出，请检查文件位置和可用空间。") }
        }
    }
    val restore = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                imported = withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openInputStream(uri)).use { stream ->
                        val result = ByteArrayOutputStream()
                        val bytes = ByteArray(8192)
                        while (true) {
                            val n = stream.read(bytes)
                            if (n == -1) break
                            require(result.size() + n <= 16 * 1024 * 1024)
                            result.write(bytes,0,n)
                        }
                        decode(result.toByteArray().decodeToString()).also { require(it.isNotEmpty()) }
                    }
                }
            } catch (_: Exception) { notify("无法读取，请选择 16 MB 内有效的币通备份。") }
        }
    }
    Editor("计划与备份",close,{ Primary("新建计划",action = create) }) {
        if (plans.isNotEmpty()) Panel {
            Head("切换计划")
            plans.forEachIndexed { i, p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable {
                        if (i == 0) close() else apply(listOf(p) + plans.filterIndexed { j,_ -> j != i })
                    }.padding(vertical = 6.dp)) {
                        Text(p.name,color = if (i == 0) accent else colors.onSurface,fontWeight = FontWeight.Medium)
                        Caption("${p.start} · ${p.entries.size}/${p.count} 期 · ${p.unit}")
                    }
                    if (i == 0) Chip("当前")
                    IconButton({ deleting = i }) { Icon(Icons.Outlined.Delete,"删除${p.name}",tint = muted) }
                }
            }
        }
        Panel {
            Head("本地备份")
            Caption("卸载会清除应用数据。备份包含所有计划与备注，采用明文 JSON，请选择设备上的安全位置保存。")
            if (plans.isNotEmpty()) OutlinedButton({ export.launch("BiTong-${LocalDate.now()}.json") },Modifier.fillMaxWidth()) { Text("导出全部计划") }
            OutlinedButton({ restore.launch(arrayOf("*/*")) },Modifier.fillMaxWidth()) { Text("导入本地备份") }
        }
        Caption("币通  1.0.0  ·  纯本地运行，无账号、无联网权限")
    }
    imported?.let { data ->
        Confirm("导入 ${data.size} 个计划？","将作为新计划添加，保留现有数据。重复导入会产生副本。",{ imported = null }) {
            apply(data + plans)
        }
    }
    if (deleting in plans.indices) Confirm("删除「${plans[deleting].name}」？","计划与全部结算记录将永久删除。",{ deleting = -1 }) {
        apply(plans.filterIndexed { i,_ -> i != deleting })
    }
}
