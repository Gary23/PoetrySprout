package cn.falimora.poetry.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.PoetryScheduler
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.ui.PoetryUiState
import cn.falimora.poetry.ui.home.StatusTag
import cn.falimora.poetry.ui.theme.PoetryColors
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable
fun StatsScreen(
    uiState: PoetryUiState,
    cloudEmail: String?,
    syncing: Boolean,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onCloudLogin: (String, String, Boolean) -> Unit,
    onCloudLogout: () -> Unit,
    onSyncNow: () -> Unit
) {
    val s = uiState.settings
    val graduated = uiState.poems.count { it.graduatedAtMs != null }
    val activeCount = uiState.poems.count { it.status == PoemStatus.ACTIVE.name }
    val learning = uiState.poems.count { it.status == PoemStatus.LEARNING.name }

    var emailInput by remember { mutableStateOf("") }
    var pwdInput by remember { mutableStateOf("") }
    var serverUrlInput by remember(s.serverBaseUrl) { mutableStateOf(s.serverBaseUrl) }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // 左侧：成长数据总览 + 30天热力图 + 易错难诗关注榜
        Column(
            modifier = Modifier
                .weight(1.15f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(PoetryColors.CardBg)
                    .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                    .padding(18.dp)
            ) {
                Text("学习总览（${s.childNickname}）", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KpiBox(uiState.poems.size.toString(), "已加入古诗", PoetryColors.Ink, Modifier.weight(1f))
                    KpiBox(graduated.toString(), "硕果已毕业", PoetryColors.Success, Modifier.weight(1f))
                    KpiBox(activeCount.toString(), "曲线巩固中", PoetryColors.Primary, Modifier.weight(1f))
                    KpiBox(learning.toString(), "初学进行中", PoetryColors.Warn, Modifier.weight(1f))
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text("近 30 天打卡热力图", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink2)
                Spacer(modifier = Modifier.height(8.dp))

                val today = LocalDate.now()
                val logDateCounts = remember(uiState.validLogs) {
                    uiState.validLogs.groupingBy {
                        PoetryScheduler.toLogicalDate(it.reviewedAtMs, s.dayCutoffHour)
                    }.eachCount()
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (row in 0..1) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (col in 0..14) {
                                val dayOffset = 29 - (row * 15 + col)
                                val d = today.minusDays(dayOffset.toLong())
                                val cnt = logDateCounts[d] ?: 0
                                val color = when {
                                    cnt == 0 -> Color(0xFFEDE6D8)
                                    cnt == 1 -> Color(0xFFCBE7E0)
                                    cnt <= 3 -> Color(0xFF82C7B9)
                                    cnt <= 5 -> PoetryColors.Primary
                                    else -> PoetryColors.PrimaryDark
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(color)
                                )
                            }
                        }
                    }
                }
            }

            // 重点难诗与易错句榜
            val leeches = remember(uiState.poems) {
                uiState.poems.filter { it.isLeech || it.totalLapses > 0 }.sortedByDescending { it.totalLapses }.take(6)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(PoetryColors.CardBg)
                    .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                    .padding(18.dp)
            ) {
                Text("重点关照诗（易忘与易错句）", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                Spacer(modifier = Modifier.height(10.dp))
                if (leeches.isEmpty()) {
                    Text("目前没有高频遗忘的古诗，记忆状态很稳哦 🎉", fontSize = 13.sp, color = PoetryColors.Ink3)
                } else {
                    leeches.forEach { p ->
                        val weakLine = p.weakLineIndices.firstOrNull()?.let { p.contentLines.getOrNull(it) } ?: "暂无特定卡壳句"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(PoetryColors.PaperBg)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("《${p.title}》 ${p.author.orEmpty()}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                                Text("易错句：$weakLine", fontSize = 12.sp, color = PoetryColors.Ink2)
                            }
                            StatusTag("遗忘 ${p.totalLapses} 次", PoetryColors.RescueSoft, PoetryColors.Rescue)
                        }
                    }
                }
            }
        }

        // 右侧：艾宾浩斯纯天级设置 + 阿里云服务器登录与同步
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(PoetryColors.CardBg)
                .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                .padding(18.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("记忆节奏与家长设置", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)

            // 稳固模式 93% / 轻松模式 90% 双选切换卡片
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val isSolid = s.targetRetention >= 0.92
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isSolid) PoetryColors.PrimarySoft else PoetryColors.PaperBg)
                        .border(1.5.dp, if (isSolid) PoetryColors.Primary else PoetryColors.Border, RoundedCornerShape(14.dp))
                        .clickable { onUpdateSettings { it.copy(targetRetention = 0.93) } }
                        .padding(12.dp)
                ) {
                    Text("🛡️ 稳固模式 (93%)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("默认推荐 · 巩固更扎实", fontSize = 11.sp, color = PoetryColors.Ink2)
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (!isSolid) PoetryColors.PrimarySoft else PoetryColors.PaperBg)
                        .border(1.5.dp, if (!isSolid) PoetryColors.Primary else PoetryColors.Border, RoundedCornerShape(14.dp))
                        .clickable { onUpdateSettings { it.copy(targetRetention = 0.90) } }
                        .padding(12.dp)
                ) {
                    Text("🌿 轻松模式 (90%)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("间隔更宽 · 减负防倦怠", fontSize = 11.sp, color = PoetryColors.Ink2)
                }
            }

            // 每日复习上限滑块
            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("每日建议复习上限", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("${s.dailyReviewCap} 首/天", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Primary)
                }
                Slider(
                    value = s.dailyReviewCap.toFloat(),
                    onValueChange = { v -> onUpdateSettings { it.copy(dailyReviewCap = v.roundToInt()) } },
                    valueRange = 3f..15f,
                    steps = 11
                )
            }

            // 默认拼音开关
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("默认显示带声调拼音", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("背诵舞台内可随时单首切换开关", fontSize = 11.sp, color = PoetryColors.Ink3)
                }
                Switch(
                    checked = s.showPinyinByDefault,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(showPinyinByDefault = checked) } }
                )
            }

            // 家长防误触锁
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("家长防误触确认锁", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("开启后提交背诵评价前需家长二次确认", fontSize = 11.sp, color = PoetryColors.Ink3)
                }
                Switch(
                    checked = s.parentLockEnabled,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(parentLockEnabled = enabled) } }
                )
            }

            // 朗读慢速模式
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("朗读慢速模式（低年级推荐）", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("当前语速 ${String.format("%.2fx", s.ttsSpeed)}", fontSize = 11.sp, color = PoetryColors.Ink3)
                }
                Switch(
                    checked = s.ttsSpeed <= 0.9f,
                    onCheckedChange = { slow -> onUpdateSettings { it.copy(ttsSpeed = if (slow) 0.82f else 1.0f) } }
                )
            }

            // 阿里云私有后端同步区
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(PoetryColors.PrimarySoft)
                    .border(1.dp, Color(0xFFC5E2DC), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("☁️ 阿里云私有后端同步", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.PrimaryDark)
                    StatusTag(if (cloudEmail != null) "已登录" else "离线本地", PoetryColors.CardBg, PoetryColors.PrimaryDark)
                }
                OutlinedTextField(
                    value = serverUrlInput,
                    onValueChange = {
                        serverUrlInput = it
                        onUpdateSettings { cur -> cur.copy(serverBaseUrl = it.trim()) }
                    },
                    label = { Text("服务器地址（HTTPS / 隧道）", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (cloudEmail == null) {
                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = { emailInput = it },
                        label = { Text("账号邮箱", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pwdInput,
                        onValueChange = { pwdInput = it },
                        label = { Text("密码（不少于 6 位）", fontSize = 11.sp) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onCloudLogin(emailInput, pwdInput, false) },
                            enabled = emailInput.isNotBlank() && pwdInput.length >= 6,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary)
                        ) {
                            Text("登录同步")
                        }
                        OutlinedButton(
                            onClick = { onCloudLogin(emailInput, pwdInput, true) },
                            enabled = emailInput.isNotBlank() && pwdInput.length >= 6,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("新注册")
                        }
                    }
                } else {
                    Text("当前账号：$cloudEmail", fontSize = 12.sp, color = PoetryColors.Ink)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onSyncNow,
                            enabled = !syncing,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary)
                        ) {
                            Text(if (syncing) "同步中..." else "立即同步至阿里云")
                        }
                        OutlinedButton(onClick = onCloudLogout) {
                            Text("退出")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiBox(value: String, label: String, color: Color, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(PoetryColors.PaperBg)
            .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(14.dp))
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color)
        Text(label, fontSize = 11.sp, color = PoetryColors.Ink3)
    }
}
