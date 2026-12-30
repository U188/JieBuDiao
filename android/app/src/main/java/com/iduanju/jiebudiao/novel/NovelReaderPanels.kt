package com.iduanju.jiebudiao.novel

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.iduanju.jiebudiao.core.novel.*
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjColors
import com.iduanju.jiebudiao.ui.theme.LocalSkin
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.*

private val Digits=TextStyle(fontFeatureSettings="tnum")

/** The app palette on the reading theme's paper, so every shared control inside the reader follows it. */
@Composable internal fun readerColors(theme: Int): IdjColors {
    val skin = LocalSkin.current
    return remember(theme, skin) {
        val paper = ReaderPalette.of(theme)
        val secondary = Color(paper.secondary)
        val track = Color(paper.track)
        val controls = skin.branch(theme == 3).novel
        controls.copy(
            bg = Color(paper.bg), surface = Color(paper.panel), elevated = track, overlayColors = null,
            text = Color(paper.ink), secondary = secondary, tertiary = secondary.copy(alpha = .65f),
            accentSoft = controls.accent.copy(alpha = .12f), accentLine = controls.accent.copy(alpha = .6f),
            glass = track.copy(alpha = .75f), glassBorder = secondary.copy(alpha = .2f), hairline = secondary.copy(alpha = .15f),
            card = Color(paper.bg).copy(alpha = .7f), cardBorder = secondary.copy(alpha = .12f),
            thumb = Color(paper.thumb), sheet = Color(paper.panel),
            danger = if (controls.dark) Color(0xFFFF6B6B) else Color(0xFFB34747),
        )
    }
}

@Composable internal fun ReaderInfoPanel(title:String,author:String,cover:String,chapters:Int,source:String,addedAt:Long,timeMs:Long,s:ReaderSettings){
    val p=ReaderPalette.of(s.theme);val ink=Color(p.ink);val secondary=Color(p.secondary)
    val added=remember(addedAt){if(addedAt>0)java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(),"MMMd"),java.util.Locale.getDefault()).format(java.util.Date(addedAt)) else "—"}
    @Composable fun cell(v:String,k:String){Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){Text(v,color=ink,fontSize=15.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis);Text(k,color=secondary,fontSize=11.sp,lineHeight=13.sp)}}
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(p.bg).copy(alpha=.7f)).padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        Row(verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)){Text(title,color=ink,fontSize=18.sp,lineHeight=22.sp,fontWeight=FontWeight.Bold,maxLines=2);Text((if(author.isBlank())"" else "$author · ")+"时长 ${timeMs/3600000}时${timeMs/60000%60}分",color=secondary,fontSize=13.sp,lineHeight=16.sp)}
            if(cover.isNotBlank()){
                val context=LocalContext.current;val density=LocalDensity.current
                val request=remember(cover,density){with(density){ImageRequest.Builder(context).data(cover).size(52.dp.roundToPx(),72.dp.roundToPx()).build()}}
                AsyncImage(request,null,Modifier.size(52.dp,72.dp).clip(RoundedCornerShape(5.dp)),contentScale=ContentScale.Crop)
            }
        }
        Hairline()
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf("$chapters" to "章节",source to "书源",added to "导入").forEach{(v,k)->Box(Modifier.weight(1f),contentAlignment=Alignment.Center){cell(v,k)}}}
    }
}

@Composable internal fun ReaderProgressStats(fraction:Float,current:Int,total:Int,timeMs:Long,s:ReaderSettings){
    val p=ReaderPalette.of(s.theme)
    @Composable fun cell(big:String,unit:String,sub:String){Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){Row(verticalAlignment=Alignment.Bottom){Text(big,color=Color(p.ink),fontSize=22.sp,lineHeight=26.sp,fontWeight=FontWeight.SemiBold,style=Digits);Text(unit,color=Color(p.ink),fontSize=12.sp,modifier=Modifier.padding(bottom=2.dp))};Text(sub,color=Color(p.secondary),fontSize=11.sp,lineHeight=13.sp)}}
    @Composable fun rule()=Box(Modifier.width(1.dp).height(34.dp).background(Color(p.secondary).copy(alpha=.2f)))
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Box(Modifier.weight(1f),contentAlignment=Alignment.Center){cell("${(fraction*100).toInt()}","%","还剩 ${(total-current-1).coerceAtLeast(0)} 章")};rule();Box(Modifier.weight(1f),contentAlignment=Alignment.Center){cell("${if(timeMs>=3600000)timeMs/3600000 else timeMs/60000}",if(timeMs>=3600000)"小时${timeMs/60000%60}分钟" else "分钟","阅读时长")};rule();Box(Modifier.weight(1f),contentAlignment=Alignment.Center){cell("${current+1}","/$total","章节")}}
}
