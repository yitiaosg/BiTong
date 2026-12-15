package cn.bitong

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import android.app.Application
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.AndroidViewModel
import java.math.BigDecimal
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.pager.*
import androidx.compose.ui.res.painterResource
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Holds the lock across configuration changes; a new process always starts locked. */
class Gate(app: Application) : AndroidViewModel(app) {
    var locked by mutableStateOf(Prefs(app).lock)
    var hiddenAt = 0L
}

class MainActivity : ComponentActivity() {
    private val factory get() = androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory(application)
    private val ledger: Ledger by viewModels { factory }
    private val exchange: Exchange by viewModels { factory }
    private val gate: Gate by viewModels { factory }
    private val confirm = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) gate.locked = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TongTheme {
                Box(Modifier.fillMaxSize()) {
                    App(ledger, exchange)
                    if (gate.locked) LockScreen(::unlock) { moveTaskToBack(true) }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val prefs = Prefs(this)
        if (!prefs.lock) gate.locked = false
        else if (gate.hiddenAt != 0L && SystemClock.elapsedRealtime() - gate.hiddenAt > 30_000) gate.locked = true
        exchange.start()
    }

    override fun onStop() {
        super.onStop()
        exchange.stop()
        if (!isChangingConfigurations) gate.hiddenAt = SystemClock.elapsedRealtime()
    }

    private fun unlock() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isDeviceSecure) {
            gate.locked = false
            return
        }
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                gate.locked = false
            }
        }
        when {
            Build.VERSION.SDK_INT >= 30 -> BiometricPrompt.Builder(this).setTitle("解锁币通")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                .build().authenticate(CancellationSignal(), mainExecutor, callback)
            Build.VERSION.SDK_INT == 29 -> {
                @Suppress("DEPRECATION")
                val prompt = BiometricPrompt.Builder(this).setTitle("解锁币通").setDeviceCredentialAllowed(true).build()
                prompt.authenticate(CancellationSignal(), mainExecutor, callback)
            }
            else -> {
                @Suppress("DEPRECATION")
                val intent = keyguard.createConfirmDeviceCredentialIntent("解锁币通", null)
                if (intent == null) gate.locked = false else confirm.launch(intent)
            }
        }
    }
}

@Composable
private fun LockScreen(unlock: () -> Unit, leave: () -> Unit) {
    BackHandler(onBack = leave)
    LaunchedEffect(Unit) { unlock() }
    Column(Modifier.fillMaxSize().background(colors.background)
        .clickable(interactionSource = null, indication = null) {}
        .safeDrawingPadding().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)) {
        Logo(64)
        Text("币通已锁定", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Caption("使用指纹、面容或锁屏密码解锁")
        Primary("解锁", action = unlock)
    }
}

@Composable
fun Logo(size: Int = 42) {
    Image(painterResource(R.drawable.icon),null,Modifier.size(size.dp).clip(CircleShape).background(Color(0xFFE2F2FF)).graphicsLayer { scaleX = 1.55f; scaleY = 1.55f })
}

@Composable
fun App(ledger: Ledger, exchange: Exchange) {
    val plans = ledger.plans
    var route by rememberSaveable { mutableStateOf("") }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var prefill by rememberSaveable { mutableStateOf<String?>(null) }
    var generation by rememberSaveable { mutableIntStateOf(0) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        while (true) {
            today = LocalDate.now()
            delay(30000)
        }
    }
    val close = { route = "" }
    fun switch(list: List<Plan>, message: String? = null) {
        ledger.save(list, message) { generation++; close() }
    }
    Box(Modifier.fillMaxSize().background(colors.background)) {
        if (plans != null) {
            val p = plans.current()
            val r = remember(p) { p?.report() }
            val update: (Plan) -> Unit = { plan -> ledger.save(listOf(plan) + plans.drop(1)) { close() } }
            val holder = key(generation) { rememberSaveableStateHolder() }
            if (route.isEmpty()) holder.SaveableStateProvider(generation) {
                if (p == null) Welcome(today,plans.isNotEmpty(),{ route = "new" },{ route = "manage" },{ route = "settings" })
                else Dashboard(p,r!!,today,exchange,route.isEmpty(),{ route = it },{ i, target, amount ->
                    index = i
                    prefill = amount?.toPlainString()
                    route = if (target) "target" else "entry"
                },update)
            }
            when (route) {
                "manage" -> Manager(plans,today,close,{ route = "new" },::switch)
                "settings" -> Settings(exchange,close)
                "new" -> PlanEditor(null,close) { switch(listOf(it) + plans) }
                "edit" -> if (p != null) PlanEditor(p,close,update)
                "flow" -> if (p != null) FlowEditor(p,r!!,today,close,update)
                "entry", "target" -> if (p != null && r!!.row(index) != null)
                    PeriodEditor(p,r,index,route == "target",prefill?.toBigDecimalOrNull(),close,update)
            }
        } else if (!ledger.busy) Button({ ledger.read() },Modifier.align(Alignment.Center)) { Text("重新读取") }
        if (ledger.busy) LinearProgressIndicator(Modifier.align(Alignment.TopCenter).statusBarsPadding().fillMaxWidth())
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp))
    }
    ledger.undo?.let { pending ->
        LaunchedEffect(pending) {
            val result = snack.showSnackbar(pending.first, "撤销", duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) ledger.save(pending.second) { generation++ }
            else if (ledger.undo === pending) ledger.undo = null
        }
    }
    ledger.error?.let {
        AlertDialog(onDismissRequest = { ledger.error = null }, text = { Text(it) },
            confirmButton = { TextButton({ ledger.error = null }) { Text("知道了") } })
    }
}

@Composable
private fun Welcome(today: LocalDate, archived: Boolean, create: () -> Unit, manage: () -> Unit, settings: () -> Unit) {
    val example = remember(today) {
        Plan("示例","USDT",BigDecimal(10000),today.minusDays(10),Period.DAY,3,Mode.MIXED,60,
            BigDecimal("0.6"), BigDecimal(12000),entries = listOf(80,120,-60,170,40,-110,160,70,-40,130).map { Entry(BigDecimal(it)) })
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp, vertical = 24.dp),verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Logo(48)
            Text("  币通",fontSize = 25.sp,fontWeight = FontWeight.Bold,modifier = Modifier.weight(1f))
            Chip("本地记账")
        }
        Text("规划交易目标\n跟踪每一期盈亏",fontSize = 31.sp,lineHeight = 43.sp,fontWeight = FontWeight.Bold)
        Caption("示例计划  ·  仅供预览，数据不会写入账本")
        Curve(example,remember(example) { example.report() })
        Primary("新建计划",action = create)
        TextButton(manage,Modifier.fillMaxWidth()) { Text(if (archived) "恢复归档的计划或备份" else "从本地备份恢复") }
        TextButton(settings,Modifier.fillMaxWidth()) { Text("设置") }
    }
}

@Composable
private fun Dashboard(p: Plan,r: Report,today: LocalDate,exchange: Exchange,visible: Boolean,open: (String) -> Unit,
                      select: (Int, Boolean, Money?) -> Unit,update: (Plan) -> Unit) {
    val pages = rememberPagerState { 3 }
    val dragged by pages.interactionSource.collectIsDraggedAsState()
    val scope = rememberCoroutineScope()
    fun go(page: Int) { scope.launch { pages.animateScrollToPage(page) } }
    BackHandler(enabled = visible && pages.currentPage != 0) { go(0) }
    val layer = rememberLayerBackdrop()
    Scaffold(contentWindowInsets = WindowInsets(0),bottomBar = {
        LiquidTabBar(listOf("概览","规划","复盘"),listOf(Icons.Outlined.Home, Icons.Outlined.DateRange,curveIcon),
            pages.currentPage,layer,position = {
                if (dragged) pages.currentPage + pages.currentPageOffsetFraction else pages.targetPage.toFloat()
            },onSelect = ::go)
    }) { padding ->
        Column(Modifier.fillMaxSize().layerBackdrop(layer).background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            Row(Modifier.padding(horizontal = 18.dp,vertical = 10.dp),verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { open("manage") },
                    verticalAlignment = Alignment.CenterVertically) {
                    Logo()
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name,Modifier.weight(1f,false),maxLines = 1,overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.Bold,fontSize = 21.sp)
                            Icon(Icons.Outlined.ArrowDropDown,"管理计划")
                        }
                        Caption("${p.mode.label}  ·  ${p.frequency}  ·  ${p.unit}")
                    }
                }
                IconButton({ open("settings") }) {
                    Icon(Icons.Outlined.Settings,"设置",tint = muted)
                }
                IconButton({ open("new") },Modifier.background(colors.surface,CircleShape)) {
                    Icon(Icons.Outlined.Add,"新建计划",tint = accent)
                }
            }
            val bottom = padding.calculateBottomPadding()
            HorizontalPager(pages, Modifier.fillMaxSize()) { page ->
                when (page) {
                    0 -> Overview(p,r,today,bottom,exchange,{ i, amount -> select(i,false,amount) },{ go(1) },{ open("flow") },update)
                    1 -> Schedule(p,r,bottom,{ open("edit") },{ update(p.copy(auto = it)) },{ select(it,true,null) })
                    2 -> History(p,r,bottom,{ select(it,false,null) },update)
                }
            }
        }
    }
}
