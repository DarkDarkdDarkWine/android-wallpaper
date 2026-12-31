package app.riying.wallpaper

import android.graphics.Bitmap
import android.util.Size
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable internal fun PreviewEditor(vm: WallpaperModel, s: State, preview: Preview) {
    val p = preview.photo
    val ratio = vm.screen.width.toFloat() / vm.screen.height
    val srcRatio = preview.size.width.toFloat() / preview.size.height
    val ctx = LocalContext.current
    val file = remember(p) { Gallery.file(ctx,p) }
    var crop by remember(preview) { mutableStateOf(preview.crop) }
    var target by remember(preview) { mutableStateOf(s.target) }
    var overlay by remember(preview) { mutableStateOf(true) }
    var confirm by remember(preview) { mutableStateOf(false) }
    var failed by remember(preview) { mutableStateOf(false) }
    var full by remember(file,crop.fit) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file,crop.fit) {
        if(crop.fit) {
            full = withContext(Dispatchers.IO) {
                runCatching { Pictures.render(file,Size(640,(640/ratio).roundToInt()),Crop(fit=true)) }.getOrNull()
            }
            if(full == null) failed = true
        }
    }
    Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding()
        .padding(horizontal=18.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
            CircleAction(Icons.Default.Close,"关闭预览") { vm.preview=null }
            Column(Modifier.padding(start=13.dp).weight(1f)) {
                Text(if(preview.enable) "轮换首图" else p.title, fontSize=18.sp,fontWeight=FontWeight.SemiBold)
                Text(p.width.toString()+" × "+p.height, color=Soft, fontSize=12.sp)
            }
            Heart(vm,s,p.copy(crop=crop))
            MoreMenu(vm,s,p)
        }
        Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
            BoxWithConstraints(Modifier.aspectRatio(ratio,matchHeightConstraintsFirst=true)
                .clip(RoundedCornerShape(26.dp)).background(SurfaceGreen)
                .pointerInput(preview,crop.fit) {
                    if(!crop.fit) detectDragGestures { change, delta ->
                        change.consume()
                        val extraX = size.width * (srcRatio/ratio-1f)
                        val extraY = size.height * (ratio/srcRatio-1f)
                        crop = crop.copy(
                            x=if(extraX>1f) (crop.x-delta.x/extraX).coerceIn(0f,1f) else crop.x,
                            y=if(extraY>1f) (crop.y-delta.y/extraY).coerceIn(0f,1f) else crop.y
                        )
                    }
                }) {
                if(crop.fit) {
                    full?.let { Image(it.asImageBitmap(),p.title,Modifier.fillMaxSize(),contentScale=ContentScale.FillBounds) }
                        ?: CircularProgressIndicator(Modifier.align(Alignment.Center))
                } else {
                    AsyncImage(file,p.title,modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Crop,
                        alignment=BiasAlignment(crop.x*2-1,crop.y*2-1),onError={failed=true})
                }
                if(overlay && target != Target.HOME) {
                    val font = (maxWidth.value * .20f).sp
                    Text("08:00",modifier=Modifier.align(Alignment.TopCenter).padding(top=maxHeight*.10f),
                        fontSize=font,color=Color.White,fontWeight=FontWeight.Light)
                } else if (overlay) {
                    val iconSize = maxWidth * .15f
                    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom=maxHeight*.05f),
                        horizontalArrangement=Arrangement.SpaceEvenly) {
                        listOf(Icons.Default.Home,Icons.Default.Call,Icons.Default.Email,Icons.Default.Settings).forEach {
                            Icon(it,null,Modifier.size(iconSize)
                                .background(Color.White.copy(.85f),RoundedCornerShape(28)).padding(5.dp),tint=Ink)
                        }
                    }
                }
                if(failed) Text("无法预览此图片", Modifier.align(Alignment.Center))
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
            TextButton({crop=preview.crop;failed=false}) { Text("重置") }
            TextButton({crop=crop.copy(fit=!crop.fit);failed=false}) { Text(if(crop.fit) "裁切铺满" else "模糊填边") }
            TextButton({overlay=!overlay}) { Text(if(overlay) "隐藏模拟" else "显示模拟") }
        }
        Text(if(crop.fit) "完整保留原图，空白区域使用模糊背景" else "拖动调整构图，桌面图标和时钟仅供参考",
            color=Soft,fontSize=12.sp,modifier=Modifier.padding(bottom=11.dp))
        Options(Target.entries.map { it.label },target.ordinal) { target=Target.entries[it] }
        Box(Modifier.fillMaxWidth().padding(vertical=13.dp)) {
            when {
                s.isBlocked(p) -> Primary("取消屏蔽",Modifier.fillMaxWidth()) {vm.block(p)}
                else -> Primary(if(preview.enable) "设置并开启自动更换" else "设置为" +
                    (if(target==Target.BOTH) "桌面和锁屏" else target.label) + "壁纸",Modifier.fillMaxWidth()) {
                    if(failed || (crop.fit && full==null)) vm.toast("请等待预览完成或切换裁切方式")
                    else if(s.history.isEmpty() || preview.enable || (s.enabled && target!=s.target)) confirm=true
                    else vm.apply(p.copy(crop=crop), target, false)
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest={confirm=false},
        title={Text(if(preview.enable) "现在设置并开启轮换？" else "替换壁纸？")},
        text={Text(buildString {
            append("将立即更换")
            append(if(target==Target.BOTH) "桌面和锁屏" else target.label)
            append("壁纸。")
            if(preview.enable) {
                append(if(s.hours==24) "以后每天约 " + s.morning + " 点" else "以后约每 " + s.hours + " 小时")
                append(if(s.localOnly) "从自选图片中更换。" else "按所选在线主题更换。网站分级不能保证图片完全符合个人偏好。")
            } else if(s.enabled && target!=s.target) append("后续轮换也会使用这个位置。")
            if(s.history.isEmpty()) append("本应用无法备份原来的系统壁纸，请先确认已保留原图。")
        })},
        confirmButton={ TextButton({ confirm=false; vm.apply(p.copy(crop=crop),target,preview.enable) }) {Text("确认设置")} },
        dismissButton={ TextButton({confirm=false}) { Text("取消") } })
}
