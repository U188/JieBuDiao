package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.R
import com.iduanju.jiebudiao.core.util.ContentFilter
import com.iduanju.jiebudiao.data.ContentFilterStore
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjType

private enum class WordGroup(val title: String, val description: String, val words: ContentFilterStore.() -> List<String>) {
    Cjk("未成年相关 · 中文", "中文及日文标题、标签", { cjk }),
    Latin("未成年相关 · 拉丁字母", "英文等按整词匹配", { latin }),
    NonConsent("非自愿题材", "仅用于黄果剧集标题与副标题", { nonConsent }),
}

@Composable
fun ContentFilterScreen(onBack: () -> Unit) {
    val app = IdjApp.instance
    val store = app.contentFilter
    var editing by rememberSaveable { mutableStateOf<WordGroup?>(null) }
    var restore by remember { mutableStateOf(false) }
    var confirmAdult by remember { mutableStateOf(false) }
    val disabled = WordGroup.entries.count { it.words(store).isEmpty() }
    val heading = when {
        disabled > 0 -> "$disabled 组过滤已关闭"
        store.isDefault -> "默认词表"
        else -> "自定义词表"
    }
    ProfileSettingsPage("内容与过滤", onBack) {
        val cover = Brush.linearGradient(listOf(Color(0xFF2D5670), Color(0xFF5488A7)))
        val light = Color(0xFFE0F1FB)
        Row(Modifier.fillMaxWidth().profileLayer(hero = true).background(cover)
            .padding(start = 17.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 13.dp)) {
                Text("内容过滤", color = light, style = profileSubtitle, fontWeight = FontWeight.Medium)
                Text(heading, Modifier.padding(vertical = 5.dp), color = Color.White, style = profileHeroTitle)
                Text("本机生效 · ${WordGroup.entries.size - disabled} 组已启用", color = light, style = IdjType.meta)
            }
            Image(painterResource(R.drawable.profile_shield), null, Modifier.fillMaxWidth(.36f).height(116.dp))
        }
        ProfileSection("过滤词表", compact = true) {
            GlassTextButton("恢复默认", enabled = !store.isDefault, fontSize = 13.sp) { restore = true }
        }
        ProfileCard {
            WordGroup.entries.forEachIndexed { index, group ->
                if (index > 0) Hairline(Modifier.padding(horizontal = 14.dp))
                val count = group.words(store).size
                LinkRow(group.title, null, sub = group.description, trailing = if (count > 0) "$count 词" else "已关闭") { editing = group }
            }
        }
        ProfileNote("清空一组词会关闭对应过滤。")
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
    if (restore) GlassConfirm(
        onDismissRequest = { restore = false }, title = "恢复全部默认词表？", confirmText = "恢复默认",
        message = "将替换你修改过的三组词表。", onConfirm = {
            store.resetToDefaults()
            restore = false
            GlassToast.show("已恢复默认词表")
        },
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
        ProfileNote(if (pending.isEmpty()) "保存空词表将关闭本组过滤" else "${pending.size} 个词")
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
