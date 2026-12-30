package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.R
import com.iduanju.jiebudiao.core.util.ContentFilter
import com.iduanju.jiebudiao.data.ContentFilterStore
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

private enum class WordGroup(val title: String, val description: String, val words: ContentFilterStore.() -> List<String>) {
    Cjk("包含匹配", "标题或标签中包含指定词语", { cjk }),
    Latin("整词匹配", "适用于英文等拉丁字母词语", { latin }),
    NonConsent("黄果专用", "仅匹配剧集标题与副标题", { nonConsent }),
}

@Composable
fun ContentFilterScreen(onBack: () -> Unit) {
    val app = IdjApp.instance
    val store = app.contentFilter
    var editing by rememberSaveable { mutableStateOf<WordGroup?>(null) }
    var confirmAdult by remember { mutableStateOf(false) }
    val wordCount = WordGroup.entries.sumOf { it.words(store).size }
    ProfileSettingsPage("内容与过滤", onBack) {
        val colors = IdjThemeColors
        Row(Modifier.fillMaxWidth().profileLayer(hero = true).profileIllustratedSurface()
            .padding(start = 17.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 13.dp)) {
                Text("自定义过滤", color = colors.secondary, style = profileSubtitle, fontWeight = FontWeight.Medium)
                Text(if (wordCount == 0) "暂无屏蔽词" else "$wordCount 个屏蔽词",
                    Modifier.padding(top = 5.dp), color = colors.text, style = profileHeroTitle)
            }
            Image(painterResource(R.drawable.profile_shield), null, Modifier.fillMaxWidth(.36f).height(116.dp), colorFilter = profileArtFilter)
        }
        ProfileSection("过滤词表", compact = true)
        ProfileCard {
            WordGroup.entries.forEachIndexed { index, group ->
                if (index > 0) Hairline(Modifier.padding(horizontal = 14.dp))
                val count = group.words(store).size
                LinkRow(group.title, null, sub = group.description, trailing = if (count > 0) "$count 词" else "添加") { editing = group }
            }
        }
        ProfileSection("内容可见性")
        ProfileCard {
            SwitchRow("显示成人片源", Icons.Outlined.Lock, "仅限年满 18 周岁，不更改过滤词表", app.cms.adultUnlocked) {
                if (it) confirmAdult = true else app.cms.adultUnlocked = false
            }
        }
    }
    if (confirmAdult) GlassConfirm(
        onDismissRequest = { confirmAdult = false }, title = "显示成人片源？", confirmText = "我已年满 18 周岁",
        message = "仅限年满 18 周岁的用户。开启后你自行安装的成人片源与漫画插件才会显示，可随时在这里关闭。",
        onConfirm = { app.cms.adultUnlocked = true; confirmAdult = false },
    )
    editing?.let { group ->
        WordEditor(group, group.words(store), onDismiss = { editing = null }) { words ->
            when (group) {
                WordGroup.Cjk -> store.save(words, store.latin, store.nonConsent)
                WordGroup.Latin -> store.save(store.cjk, words, store.nonConsent)
                WordGroup.NonConsent -> store.save(store.cjk, store.latin, words)
            }
            editing = null
            GlassToast.show(if (words.isEmpty()) "已关闭本组过滤" else "词表已保存并生效")
        }
    }
}

@Composable
private fun WordEditor(group: WordGroup, initial: List<String>, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    var draft by rememberSaveable(group) { mutableStateOf(ContentFilter.encode(initial)) }
    val pending = remember(draft) { ContentFilter.parse(draft) }
    var clear by remember { mutableStateOf(false) }
    GlassBottomSheet(onDismiss, title = group.title, scroll = true) {
        ProfileNote("${group.description}，自动去重。")
        GlassTextField(draft, { draft = it }, placeholder = "每行一个词", singleLine = false, minLines = 5, maxLines = 10)
        if (pending.isNotEmpty()) ProfileNote("${pending.size} 个词")
        else if (initial.isNotEmpty()) ProfileNote("保存空词表将关闭本组过滤")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton("取消", Modifier.weight(1f), tone = ButtonTone.Glass, onClick = onDismiss)
            GlassButton("保存", Modifier.weight(1f), enabled = pending != initial) {
                if (pending.isEmpty()) clear = true else onSave(pending)
            }
        }
    }
    if (clear) GlassConfirm(
        onDismissRequest = { clear = false }, title = "关闭这组过滤？", confirmText = "确认清空", destructive = true,
        message = "词表为空，将不再过滤这一组内容。", onConfirm = { onSave(emptyList()) },
    )
}
