package app.riying.wallpaper

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable private fun Label(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.padding(start=2.dp,top=20.dp,bottom=9.dp),fontSize=14.sp,color=Soft)
}

@Composable private fun SettingRow(title: String, value: String = "", click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(SurfaceGreen)
        .clickable(onClick=click).padding(horizontal=16.dp,vertical=15.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),fontSize=15.sp)
        Text(value,color=Soft,fontSize=13.sp)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=Soft,modifier=Modifier.size(21.dp))
    }
}

@Composable private fun Hint(text: String) {
    Text(text,Modifier.padding(top=9.dp,start=2.dp),color=Soft,fontSize=13.sp,lineHeight=20.sp)
}

@Composable internal fun Preferences(vm: WallpaperModel, state: State) {
    var dialog by remember { mutableStateOf("") }
    val on = state.enabled
    Column(Modifier.statusBarsPadding().fillMaxSize()) {
        Title("自动更换")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=18.dp)) {
            Column(Modifier.fillMaxWidth().clip(Round).background(if(on) Mint else SurfaceGreen).padding(18.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if(on) "轮换中" else "手动模式",fontSize=20.sp,fontWeight=FontWeight.Bold,
                            color=if(on) Ink else Mint)
                        Spacer(Modifier.height(4.dp))
                        Text(if(on) "下次约 " + moment(state.nextAt) else "开启前会先预览第一张",
                            fontSize=13.sp,color=if(on) Ink else Soft)
                    }
                    if(on) Button(onClick={ vm.configure { it.copy(enabled=false,status="已暂停自动更换") } },
                        colors=ButtonDefaults.buttonColors(Ink,Mint)) { Text("暂停") }
                    else Button(onClick={ vm.open(enable=true) }) { Text("开启") }
                }
                if(state.status.isNotBlank()) Text(state.status,Modifier.padding(top=10.dp),
                    color=if(on) Ink else Soft,fontSize=13.sp)
            }
            Label("壁纸来源")
            Options(listOf("在线主题","仅自选"),if(state.localOnly) 1 else 0) { i ->
                if ((i==1)!=state.localOnly) vm.configure { it.copy(localOnly=i==1, enabled=false,status="图源已切换，请预览后开启") }
            }
            Spacer(Modifier.height(10.dp))
            if (state.localOnly) {
                SettingRow("自选图库",state.ready.toString()+" 张") { vm.page=1; vm.collection=1 }
                Hint("仅轮换导入和收藏的照片，不从网络补图。需至少两张不同图片。")
            } else {
                SettingRow("主题偏好",state.selected.size.toString()+" 个主题") { dialog="themes" }
                Spacer(Modifier.height(10.dp))
                val mode = when {
                    state.custom.isNotEmpty() -> 2
                    state.balanced -> 1
                    else -> 0
                }
                Options(listOf("人像优先","均衡随机","自定义"),mode) { i ->
                    if (i==2) dialog="weights"
                    else if (i!=mode) vm.configure { it.copy(balanced=i==1,custom=emptyMap()) }
                }
                Hint(when(mode) {
                    2 -> "点自定义可调整各主题出现的频率。"
                    1 -> "仅在所选主题中均衡抽取。"
                    else -> "默认配比约六成人像。实际比例随所选主题和可用图片变化。"
                })
            }
            Label("更换位置")
            Options(Target.entries.map { it.label }, state.target.ordinal) { i ->
                if (state.target.ordinal != i) vm.configure { it.copy(target=Target.entries[i],enabled=false,status="位置已切换，请重新开启") }
            }
            Label("频率")
            val hours = listOf(24,12,6)
            Options(listOf("每天","每 12 小时","每 6 小时"), hours.indexOf(state.hours)) { i ->
                if(state.hours!=hours[i]) vm.configure { it.copy(hours=hours[i]) }
            }
            if (state.hours==24) {
                Spacer(Modifier.height(10.dp))
                SettingRow("每天更换时间","%02d:00".format(state.morning)) { dialog="clock" }
            }
            Hint("系统省电可能推迟执行。检测到你手动更换了系统壁纸时，自动更换会暂停。")
            Label("存储与网络")
            if (!state.localOnly) {
                Row(Modifier.fillMaxWidth().padding(start=2.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("仅 Wi-Fi 下载原图",fontSize=15.sp)
                        Text("已预存 " + state.queue.size + " / 5 张，缩略图不受限",fontSize=12.sp,color=Soft)
                    }
                    Switch(state.wifiOnly,{ value -> vm.configure { it.copy(wifiOnly=value) } })
                }
                Spacer(Modifier.height(10.dp))
            }
            SettingRow("已屏蔽", state.blocked.size.toString()+" 张") {dialog="blocked"}
            Spacer(Modifier.height(8.dp))
            SettingRow("清理缓存") { dialog="clear" }
            Hint("${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME}  ·  图源 Wallhaven，仅取站内 SFW 分级。人脸检测在设备上进行。ML Kit 可能发送使用及性能指标。")
            Spacer(Modifier.height(24.dp))
        }
    }
    when(dialog) {
        "weights" -> Weights(state, { dialog="" }) { values ->
            vm.configure { it.copy(custom=values) }
            dialog=""
        }
        "themes" -> ThemeDialog(state, { dialog="" }) { selection ->
            vm.configure { it.copy(selected=selection) }
            dialog=""
        }
        "clock" -> AlertDialog(onDismissRequest={dialog=""},title={ Text("选择大约几点换图") },
            text={
                LazyVerticalGrid(GridCells.Fixed(4),modifier=Modifier.heightIn(max=360.dp)) {
                    items(24) { i ->
                        TextButton({ vm.configure { it.copy(morning=i) };dialog="" }) {
                            Text("%02d:00".format(i),color=if(i==state.morning) Coral else Mint, fontSize=13.sp,maxLines=1)
                        }
                    }
                }
            },confirmButton={TextButton({dialog=""}) {Text("关闭")}})
        "blocked" -> AlertDialog(onDismissRequest={dialog=""},title={Text("已屏蔽")},
            text={
                if(state.blocked.isEmpty()) Text("暂时没有屏蔽的图片")
                else LazyColumn(Modifier.heightIn(max=400.dp)) {
                    items(state.blocked,key={it.id}) { p ->
                        Row(Modifier.fillMaxWidth().padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(p.title+" · "+p.id.takeLast(6),Modifier.weight(1f),fontSize=14.sp)
                            TextButton({vm.block(p)}) {Text("恢复")}
                        }
                    }
                }
            },confirmButton={ TextButton({dialog=""}) {Text("完成")} })
        "clear" -> AlertDialog(onDismissRequest={dialog=""},title={Text("清理临时图片？")},
            text={ Text("保留已收藏、导入和最近使用的图片。若已开启在线轮换，会重新预存壁纸。") },
            confirmButton={TextButton({dialog="";vm.clearCache()}){Text("清理")}},
            dismissButton={TextButton({dialog=""}){Text("取消")}})
    }
}

@Composable private fun Weights(s: State, dismiss: () -> Unit, save: (Map<String, Int>) -> Unit) {
    var weights by remember {
        mutableStateOf(topics.associate { it.id to (s.custom[it.id] ?: if(s.balanced) 5 else it.weight) })
    }
    val visible = topics.filter { it.id in s.selected }
    val total = visible.sumOf { weights.getValue(it.id) }
    AlertDialog(onDismissRequest=dismiss,title={ Text("自定义频率") },
        text={
            Column {
                Text("拖动调整预计占比。跳过重复或不合适的图片时，实际占比会变化。",fontSize=13.sp)
                LazyColumn(Modifier.heightIn(max=350.dp)) {
                    items(visible,key={it.id}) { t ->
                        val weight = weights.getValue(t.id)
                        Row(Modifier.padding(top=12.dp)) {
                            Text(t.label,Modifier.weight(1f))
                            Text("%.1f%%".format(100f*weight/total),color=Mint)
                        }
                        Slider(weight.toFloat(), { weights=weights+(t.id to it.toInt()) },
                            valueRange=1f..20f,steps=18)
                    }
                }
            }
        },confirmButton={TextButton({save(weights)}) {Text("保存")}},
        dismissButton={TextButton(dismiss) {Text("取消")}})
}

@Composable private fun ThemeDialog(state: State, dismiss: () -> Unit, apply: (Set<String>) -> Unit) {
    var chosen by remember { mutableStateOf(state.selected) }
    AlertDialog(onDismissRequest=dismiss,
        title={Text("轮换主题 · "+chosen.size)},
        text={
            Column {
                Row {
                    TextButton({chosen=topics.map { it.id }.toSet()}) {Text("全选")}
                    TextButton({chosen=topics.filter {it.category=="001"}.map{it.id}.toSet()}) {Text("只选人像")}
                    TextButton({chosen=emptySet()}) {Text("清空")}
                }
                LazyVerticalGrid(GridCells.Fixed(2),Modifier.heightIn(max=360.dp),
                    verticalArrangement=Arrangement.spacedBy(8.dp), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    items(topics,key={it.id}) { t ->
                        val on = t.id in chosen
                        Row(Modifier.clip(RoundedCornerShape(14.dp)).background(if (on) Mint else SurfaceGreen)
                            .clickable {chosen= if(on) chosen-t.id else chosen+t.id}
                            .padding(horizontal=10.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(t.label,Modifier.weight(1f),fontSize=14.sp,color=if(on) Ink else Soft)
                            if(on) Icon(Icons.Default.Check,null,Modifier.size(16.dp),tint=Ink)
                        }
                    }
                }
            }
        },
        confirmButton={TextButton({apply(chosen)},enabled=chosen.isNotEmpty()) {Text("保存")}},
        dismissButton={TextButton(dismiss) {Text("取消")}})
}
