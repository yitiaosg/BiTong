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
import android.os.Bundle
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

class MainActivity : ComponentActivity() {
    private val ledger: Ledger by viewModels { androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory(application) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { TongTheme { App(ledger) } }
    }
}

@Composable
fun Logo(size: Int = 42) {
    Image(painterResource(R.drawable.icon),null,Modifier.size(size.dp).clip(CircleShape).background(Color(0xFFE2F2FF)).graphicsLayer { scaleX = 1.55f; scaleY = 1.55f })
}

@Composable
fun App(ledger: Ledger) {
    val plans = ledger.plans
    var route by rememberSaveable { mutableStateOf("") }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var generation by rememberSaveable { mutableIntStateOf(0) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            today = LocalDate.now()
            delay(30000)
        }
    }
    val close = { route = "" }
    fun switch(list: List<Plan>) {
        ledger.save(list) { generation++; close() }
    }
    Box(Modifier.fillMaxSize().background(colors.background)) {
        if (plans != null) {
            val p = plans.firstOrNull()
            val r = remember(p) { p?.report() }
            val update: (Plan) -> Unit = { plan -> ledger.save(listOf(plan) + plans.drop(1), close) }
            val holder = key(generation) { rememberSaveableStateHolder() }
            if (route.isEmpty()) holder.SaveableStateProvider(generation) {
                if (p == null) Welcome(today,{ route = "new" },{ route = "manage" })
                else Dashboard(p,r!!,today,route.isEmpty(),{ route = it },{ i, target ->
                    index = i
                    route = if (target) "target" else "entry"
                },update)
            }
            when (route) {
                "manage" -> Manager(plans,close,{ route = "new" },::switch)
                "new" -> PlanEditor(null,close) { switch(listOf(it) + plans) }
                "edit" -> if (p != null) PlanEditor(p,close,update)
                "entry", "target" -> if (p != null && r!!.row(index) != null)
                    PeriodEditor(p,r,index,route == "target",close,update)
            }
        } else if (!ledger.busy) Button({ ledger.read() },Modifier.align(Alignment.Center)) { Text("重新读取") }
        if (ledger.busy) LinearProgressIndicator(Modifier.align(Alignment.TopCenter).statusBarsPadding().fillMaxWidth())
    }
    ledger.error?.let {
        AlertDialog(onDismissRequest = { ledger.error = null }, text = { Text(it) },
            confirmButton = { TextButton({ ledger.error = null }) { Text("知道了") } })
    }
}

@Composable
private fun Welcome(today: LocalDate, create: () -> Unit, manage: () -> Unit) {
    val example = remember(today) {
        Plan("示例","USDT",10000f,today.minusDays(10),Period.DAY,3,Mode.MIXED,60,
            0.6f, 12000f,entries = listOf(80,120,-60,170,40,-110,160,70,-40,130).map { Entry(it.toFloat()) })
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
        TextButton(manage,Modifier.fillMaxWidth()) { Text("从本地备份恢复") }
    }
}

@Composable
private fun Dashboard(p: Plan,r: Report,today: LocalDate,visible: Boolean,open: (String) -> Unit,
                      select: (Int, Boolean) -> Unit,update: (Plan) -> Unit) {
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
                IconButton({ open("new") },Modifier.background(colors.surface,CircleShape)) {
                    Icon(Icons.Outlined.Add,"新建计划",tint = accent)
                }
            }
            val bottom = padding.calculateBottomPadding()
            HorizontalPager(pages, Modifier.fillMaxSize()) { page ->
                when (page) {
                    0 -> Overview(p,r,today,bottom,{ select(it,false) },{ go(1) })
                    1 -> Schedule(p,r,bottom,{ open("edit") },{ update(p.copy(auto = it)) },{ select(it,true) })
                    2 -> History(p,r,bottom) { select(it,false) }
                }
            }
        }
    }
}
