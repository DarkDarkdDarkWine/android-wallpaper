package app.riying.wallpaper

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val Ink = Color(0xFF101716)
internal val SurfaceGreen = Color(0xFF1B2523)
internal val Soft = Color(0xFFAABBB5)
internal val Mint = Color(0xFFC1F2D6)
internal val Coral = Color(0xFFFFB291)
internal val Shade = Color(0x66091615)
internal val Round = RoundedCornerShape(22.dp)
internal fun moment(time: Long, pattern: String = "M 月 d 日 HH:mm") =
    SimpleDateFormat(pattern, Locale.CHINA).format(Date(time))

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle=SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle=SystemBarStyle.dark(Ink.toArgb()))
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Mint, onPrimary = Ink, secondary = Coral,
                surface = Ink, background = Ink, surfaceVariant = SurfaceGreen,
                onSurface = Color(0xFFF6F9F5), onBackground = Color.White,
                onSurfaceVariant = Soft, outline = Color(0xFF496059)
            )) { Surface(Modifier.fillMaxSize(),color=Ink,contentColor=Color.White) { Root() } }
        }
    }
}

@Composable private fun Root(vm: WallpaperModel = viewModel()) {
    val state by vm.library.collectAsState()
    val preview = vm.preview
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(vm) { vm.notices.collect { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(it) } }
    BackHandler(vm.busy != null || preview != null || vm.page != 0) {
        when {
            vm.busy != null -> vm.cancel()
            preview != null -> vm.preview = null
            else -> vm.page = 0
        }
    }
    Box(Modifier.fillMaxSize().background(Ink).navigationBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when(vm.page) {
                    0 -> Today(vm,state)
                    1 -> Browse(vm,state)
                    2 -> Preferences(vm,state)
                }
            }
            Row(Modifier.fillMaxWidth().height(69.dp), verticalAlignment=Alignment.CenterVertically) {
                val titles = listOf("今日","选图","自动更换")
                val symbols = listOf(Icons.Default.Home, Icons.AutoMirrored.Filled.List, Icons.Default.Settings)
                titles.forEachIndexed { index, label ->
                    val active = vm.page == index
                    val tint = if (active) Mint else Soft
                    Column(Modifier.weight(1f).fillMaxHeight().clickable(role=Role.Tab) { vm.page = index },
                        horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement=Arrangement.Center) {
                        Icon(symbols[index], null, Modifier.size(23.dp), tint = tint)
                        Spacer(Modifier.height(3.dp))
                        Text(label, fontSize=12.sp, color=tint, fontWeight=if(active) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
        if (preview != null) PreviewEditor(vm, state, preview)
        vm.busy?.let { label ->
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.62f)).clickable(
                interactionSource = null, indication = null) {}, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(Modifier.size(32.dp), strokeWidth=3.dp)
                    Spacer(Modifier.height(14.dp))
                    Text(label, color = Color.White)
                    if (vm.canCancel) TextButton(onClick=vm::cancel) { Text("取消") }
                }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top=6.dp))
    }
}

@Composable internal fun PhotoArt(photo: Photo, modifier: Modifier, crop: Crop? = null) {
    val ctx = LocalContext.current
    val cached = Gallery.file(ctx,photo)
    val model = when {
        cached.exists() -> cached
        photo.topic == "builtin" -> photo.url.replace("asset:///", "file:///android_asset/")
        photo.topic == "local" -> cached
        else -> photo.thumb
    }
    val placement = remember(crop) {
        if(crop == null || crop.fit) Alignment.Center
        else androidx.compose.ui.BiasAlignment(2*crop.x-1f, 2*crop.y-1f)
    }
    AsyncImage(model, photo.title, modifier.background(SurfaceGreen),
        error = painterResource(R.drawable.ic_launcher), contentScale= ContentScale.Crop, alignment=placement)
}

@Composable internal fun CircleAction(icon: ImageVector, desc: String, tint: Color = Color.White, action: () -> Unit) {
    IconButton(onClick=action,modifier=Modifier.size(46.dp).background(Shade, CircleShape)) {
        Icon(icon,desc,tint=tint,modifier=Modifier.size(23.dp))
    }
}

@Composable internal fun Heart(vm: WallpaperModel, state: State, p: Photo) {
    val on = state.isFavorite(p)
    CircleAction(if (on) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
        if (on) "取消收藏" else "收藏", if (on) Coral else Color.White) { vm.toggleFavorite(p) }
}

@Composable internal fun Primary(text: String, modifier: Modifier = Modifier, action: () -> Unit) {
    Button(modifier=modifier.heightIn(min=52.dp),onClick=action,
        colors=ButtonDefaults.buttonColors(containerColor=Mint,contentColor=Ink),shape=RoundedCornerShape(17.dp)) {
        Text(text,fontSize=16.sp,fontWeight=FontWeight.Bold)
    }
}

@Composable internal fun MoreMenu(vm: WallpaperModel, state: State, p: Photo) {
    var show by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    Box {
        CircleAction(Icons.Default.MoreVert,"更多操作") { show = true }
        DropdownMenu(show,{ show=false }) {
            if (p.page.isNotBlank()) DropdownMenuItem({ Text("查看原站") }, {
                show=false
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.page))) }
                    .onFailure { vm.toast("没有可用的浏览器") }
            })
            DropdownMenuItem({ Text(if(state.isBlocked(p)) "取消屏蔽" else "不再自动显示") }, {
                show=false; vm.block(p)
            })
            if(p.topic=="local") DropdownMenuItem({ Text("移出自选") }, { show=false; vm.removeLocal(p) })
        }
    }
}

@Composable private fun Today(vm: WallpaperModel, state: State) {
    val p = state.history.firstOrNull() ?: vm.recommendation
    val first = state.history.isEmpty()
    val past = state.history.getOrNull(1)
    Box(Modifier.fillMaxSize()) {
        PhotoArt(p, Modifier.fillMaxSize().clickable { vm.open(p) }, p.crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color(0x8805100D), .24f to Color.Transparent, .49f to Color.Transparent,
            .82f to Color(0xB2091413), 1f to Ink)))
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal=22.dp)) {
            Row(Modifier.fillMaxWidth().padding(top=14.dp), verticalAlignment=Alignment.CenterVertically) {
                Text(stringResource(R.string.app_name),fontSize=27.sp,letterSpacing=3.sp,fontWeight=FontWeight.Bold,color=Color.White)
                Spacer(Modifier.weight(1f))
                Box(Modifier.clip(CircleShape).background(Shade).clickable { vm.page=2 }.padding(horizontal=14.dp,vertical=10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).background(if(state.enabled) Mint else Color.White.copy(.65f),CircleShape))
                        Spacer(Modifier.width(7.dp))
                        Text(if(state.enabled) "下次约 " + moment(state.nextAt,"MM/dd HH:mm") else "自动更换已关", fontSize=12.sp, color=Color.White)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (first) "今日推荐" else "上次应用  " + moment(state.lastAt,"MM/dd HH:mm"),
                        fontSize=12.sp, letterSpacing=1.sp,color=Mint)
                    Text(p.title,fontSize=29.sp, fontWeight=FontWeight.SemiBold, color=Color.White,
                        modifier=Modifier.padding(vertical=5.dp))
                    Text(p.author, color=Color.White.copy(.8f),fontSize=13.sp)
                }
                Heart(vm,state,p)
                Spacer(Modifier.width(8.dp))
                MoreMenu(vm,state,p)
            }
            if (state.status.isNotBlank() && !state.status.endsWith("更换壁纸"))
                Text(state.status, fontSize = 13.sp, color = Coral, modifier=Modifier.padding(top=8.dp))
            Row(Modifier.fillMaxWidth().padding(top=20.dp,bottom=19.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (past != null) CircleAction(Icons.AutoMirrored.Filled.ArrowBack, "恢复上一张") { vm.open(past) }
                Primary(if(first) "预览并设置" else "换一张", Modifier.weight(1f)) {
                    if (first) vm.open(p) else vm.next()
                }
                OutlinedButton(onClick={ if(first) vm.next() else vm.open(p) },
                    modifier=Modifier.heightIn(min=52.dp), shape=RoundedCornerShape(17.dp),
                    border=BorderStroke(1.dp,Color.White.copy(.35f))) {
                    Text(if (first) "换一张" else "调整", color=Color.White,fontSize=15.sp)
                }
            }
        }
    }
}
