package app.riying.wallpaper

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable internal fun Title(text: String, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start=21.dp,end=16.dp,top=14.dp,bottom=12.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(text,Modifier.weight(1f),fontSize=28.sp,fontWeight=FontWeight.SemiBold)
        trailing()
    }
}

@Composable internal fun Options(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(SurfaceGreen).padding(4.dp)) {
        labels.forEachIndexed { index, text ->
            val active = index == selected
            Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                .background(if (active) Mint else Color.Transparent)
                .clickable { onSelect(index) }.heightIn(min=41.dp), contentAlignment=Alignment.Center) {
                Text(text,fontSize=14.sp,fontWeight=FontWeight.Medium,color=if(active) Ink else Soft)
            }
        }
    }
}

@Composable internal fun Browse(vm: WallpaperModel, state: State) {
    val pick = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) { vm.importImages(it) }
    val section = vm.collection
    val internet = section == 0 && !state.localOnly
    val data = when(section) {
        0 -> if(internet) vm.online.filterNot(state::isBlocked) else emptyList()
        1 -> state.local + bundled
        2 -> state.favorites
        else -> state.history
    }
    val grid = rememberLazyGridState()
    LaunchedEffect(internet,vm.topic,vm.latest,section) {
        grid.scrollToItem(0)
        if (internet && !vm.loading && (vm.online.isEmpty() || vm.online.first().topic != vm.topic.id)) vm.search()
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Title("选图") {
            TextButton(onClick={ pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) {
                Icon(Icons.Default.Add,null,Modifier.size(19.dp))
                Spacer(Modifier.width(4.dp))
                Text("导入照片")
            }
        }
        Box(Modifier.padding(horizontal=18.dp)) {
            Options(listOf("在线","本地","收藏","历史"),section) { vm.collection=it }
        }
        if (internet) {
            LazyRow(contentPadding=PaddingValues(horizontal=15.dp,vertical=10.dp),
                horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                items(topics,key={ it.id }) { category ->
                    val active = category == vm.topic
                    Text(category.label, modifier=Modifier.clip(CircleShape)
                        .background(if (active) Color(0xFF324840) else Color.Transparent)
                        .clickable {
                            if (!active) { vm.topic = category; vm.search() }
                        }.padding(horizontal=12.dp,vertical=11.dp),
                        color=if(active) Mint else Soft,fontSize=14.sp)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal=19.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("Wallhaven  ·  SFW 竖图",fontSize=12.sp,color=Soft,modifier=Modifier.weight(1f))
                TextButton(onClick={ vm.latest=!vm.latest; vm.search() }) {
                    Text(if(vm.latest) "最新上传  ⇅" else "收藏量  ⇅",fontSize=13.sp)
                }
                IconButton({ vm.search() }) { Icon(Icons.Default.Refresh,"重新加载",Modifier.size(21.dp),tint=Soft) }
            }
        } else {
            Text(when(section) {
                0 -> "已开启仅自选模式，不联网获取新图。"
                1 -> "选中的照片会复制到本机，单张限 40 MB。下方两张内置壁纸收藏后才会参与自选轮换。"
                2 -> "收藏的原图可以离线使用，也会加入自选轮换。"
                else -> "保留最近通过本应用设置的 30 张壁纸，点击可恢复。"
            },Modifier.padding(horizontal=21.dp,vertical=15.dp),color=Soft,fontSize=13.sp,lineHeight=20.sp)
        }
        LazyVerticalGrid(GridCells.Adaptive(150.dp),state=grid,modifier=Modifier.fillMaxSize(),
            contentPadding=PaddingValues(start=15.dp,end=15.dp,bottom=24.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            items(data,key={ it.id }) { photo ->
                Box(Modifier.fillMaxWidth().aspectRatio(.61f).clip(RoundedCornerShape(18.dp))
                    .clickable { vm.open(photo) }) {
                    PhotoArt(photo, Modifier.fillMaxSize())
                    if (photo.topic == "builtin") Text("内置", Modifier.padding(9.dp).background(Shade,CircleShape)
                        .padding(horizontal=10.dp,vertical=5.dp),fontSize=12.sp)
                    if (state.isFavorite(photo)) Icon(Icons.Default.Favorite,"已收藏",
                        Modifier.align(Alignment.TopEnd).padding(11.dp).size(21.dp),tint=Coral)
                    if(state.isBlocked(photo)) Text("已屏蔽",Modifier.align(Alignment.BottomStart)
                        .padding(9.dp).background(Shade,CircleShape).padding(horizontal=10.dp,vertical=6.dp),fontSize=12.sp)
                }
            }
            item(span={ GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(top=if(data.isEmpty()) 62.dp else 10.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    when {
                        internet && vm.loading -> CircularProgressIndicator(Modifier.size(30.dp),strokeWidth=3.dp)
                        internet && vm.searchMessage.isNotBlank() -> {
                            Text(vm.searchMessage,color=Soft)
                            TextButton({vm.search(vm.online.isEmpty())}) { Text("再试一次") }
                        }
                        internet && vm.more -> TextButton({ vm.search(false) }) { Text("加载更多") }
                        data.isEmpty() -> {
                            Text(listOf("当前只从自选图片中更换","还没有导入照片","还没有收藏壁纸","设置过的壁纸会出现在这里")[section],
                                fontSize=16.sp,color=Soft)
                            if (section == 0) TextButton({ vm.page=2 }) { Text("管理图源") }
                            if (section == 1) TextButton({ pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) { Text("从相册中选择") }
                            if (section >= 2) TextButton({ vm.page=0 }) { Text("去今日壁纸") }
                        }
                    }
                }
            }
        }
    }
}
