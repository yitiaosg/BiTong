package cn.bitong

import android.Manifest
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun Settings(exchange: Exchange, close: () -> Unit) {
    Editor("设置", close, {}) {
        OkxPanel(exchange)
        ReminderPanel()
        LockPanel()
        Panel {
            Head("关于")
            Line("版本", VERSION)
            Caption("计划与记录只保存在本机。只有连接 OKX 只读 API 后，应用才会访问所选 OKX 站点读取交易账户余额，不访问其他网络地址，也不会下单、划转或提现。")
            Disclaimer()
        }
    }
}

@Composable
private fun OkxPanel(ex: Exchange) {
    val scope = rememberCoroutineScope()
    val k = ex.key
    var removing by remember { mutableStateOf(false) }
    if (k == null) {
        // Secrets stay in memory only; they are not written to the saved instance state.
        var key by remember { mutableStateOf("") }
        var secret by remember { mutableStateOf("") }
        var passphrase by remember { mutableStateOf("") }
        var site by rememberSaveable { mutableIntStateOf(0) }
        var demo by rememberSaveable { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf<String?>(null) }
        Panel {
            Head("OKX 只读 API")
            Caption("在 OKX「API 管理」中新建 API Key，权限只勾选「读取」。币通只读取交易账户余额，打开应用后自动刷新；含交易或提现权限的 Key 会被拒绝。")
            Field("API Key", key, type = KeyboardType.Text, max = 64) { key = it.trim() }
            Secret("Secret Key", secret) { secret = it.trim() }
            Secret("Passphrase", passphrase) { passphrase = it }
            Caption("站点需与创建 Key 的站点一致")
            Segments(Site.entries.map { it.label }, site) { site = it }
            Segments(listOf("实盘","模拟盘"), if (demo) 1 else 0) { demo = it == 1 }
            message?.let { Caption(it, colors.error) }
            Primary(if (busy) "正在验证…" else "验证并连接", !busy && key.isNotEmpty() && secret.isNotEmpty() && passphrase.isNotEmpty()) {
                busy = true
                message = null
                scope.launch {
                    message = ex.connect(OkxKey(key, secret, passphrase, Site.entries[site], demo))
                    busy = false
                    if (message == null) { secret = ""; passphrase = "" }
                }
            }
            Caption("凭据经 Android 密钥库加密，只保存在本机，不会写入备份。如使用固定网络，建议在 OKX 为 Key 绑定 IP 白名单。")
        }
    } else {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Head("OKX 只读 API", Modifier.weight(1f))
                Chip(if (k.demo) "模拟盘" else "已连接")
            }
            Line("站点", "${k.site.label} · ${k.site.host}")
            Line("API Key", k.masked)
            ex.snapshot?.totalEq?.let { Line("交易账户总权益", "${it.fmt()} USD") }
            ex.error?.let { Caption(it, colors.error) }
            Caption("对照方式")
            Segments(Source.entries.map { it.label }, ex.source.ordinal) { ex.configure(source = Source.entries[it]) }
            Caption(when (ex.source) {
                Source.AUTO -> "计价单位为 USDT、USDC 等稳定币时用总权益（USD），其他币种用该币种权益。"
                Source.CURRENCY -> "读取交易账户中与计划计价单位相同币种的权益（含未实现盈亏）。"
                Source.TOTAL -> "读取交易账户总权益，以 USD 计。"
            })
            Caption("刷新间隔")
            val choices = listOf(10, 15, 30, 60)
            Segments(choices.map { "$it 秒" }, choices.indexOf(ex.interval).coerceAtLeast(0)) { ex.configure(interval = choices[it]) }
            OutlinedButton({ removing = true }, Modifier.fillMaxWidth()) { Text("断开并删除凭据", color = colors.error) }
        }
    }
    if (removing) Confirm("断开 OKX？", "将从本机删除 API 凭据，计划和记录不受影响。", { removing = false }) {
        removing = false
        ex.disconnect()
    }
}

@Composable
private fun ReminderPanel() {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var on by remember { mutableStateOf(prefs.remind) }
    var hour by remember { mutableIntStateOf(prefs.remindHour) }
    fun enable(value: Boolean) {
        prefs.remind = value
        on = value
        Reminder.schedule(context)
    }
    val permission = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (granted) enable(true)
        else Toast.makeText(context, "未获得通知权限，可在系统设置中开启。", Toast.LENGTH_LONG).show()
    }
    Panel {
        Toggle("结算提醒", "每天 ${"%02d".format(hour)}:00 检查，本期结束当天或逾期未记录时通知。", on) { value ->
            if (value && Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else enable(value)
        }
        if (on) {
            LiquidValueSlider(hour.toFloat(), {
                val h = it.roundToInt().coerceIn(0, 23)
                if (h != hour) {
                    hour = h
                    prefs.remindHour = h
                    Reminder.schedule(context)
                }
            }, 0f..23f, Modifier.fillMaxWidth(), colors.surface)
        }
    }
}

@Composable
private fun LockPanel() {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var on by remember { mutableStateOf(prefs.lock) }
    Panel {
        Toggle("应用锁", "离开应用超过 30 秒后，需用指纹、面容或锁屏密码解锁。开启后桌面小组件不显示金额。", on) { value ->
            val secure = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
            if (value && !secure) Toast.makeText(context, "请先在系统设置中设置锁屏密码。", Toast.LENGTH_LONG).show()
            else {
                prefs.lock = value
                on = value
                Widget.refresh(context)
            }
        }
    }
}
