package cn.falimora.poetry.ui.stats

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.BuildConfig
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.ChildProfileValidator
import cn.falimora.poetry.data.local.NicknameValidation
import cn.falimora.poetry.ui.HeatmapDayDetail
import cn.falimora.poetry.ui.PoetryUiState
import cn.falimora.poetry.ui.components.ChildAvatar
import cn.falimora.poetry.ui.home.StatusTag
import cn.falimora.poetry.ui.theme.PoetryColors
import kotlin.math.roundToInt

@Composable
fun StatsScreen(
    uiState: PoetryUiState,
    cloudEmail: String?,
    syncing: Boolean,
    onUpdateSyncedSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpdateChildNickname: (String) -> Unit,
    onPickAvatarUri: (Uri) -> Unit,
    onResetAvatar: () -> Unit,
    onUpdateServerBaseUrl: (String) -> Unit,
    onCloudLogin: (String, String, Boolean, String?) -> Unit,
    onCloudLogout: () -> Unit,
    onSyncNow: (String?) -> Unit
) {
    val s = uiState.settings
    val graduated = uiState.graduatedCount
    val activeCount = uiState.activeCount
    val learning = uiState.learningPoems.size

    var emailInput by remember { mutableStateOf("") }
    var pwdInput by remember { mutableStateOf("") }
    var serverUrlInput by remember(s.serverBaseUrl) { mutableStateOf(s.serverBaseUrl) }
    var nicknameInput by remember(s.childNickname) { mutableStateOf(s.childNickname) }

    val getContentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) onPickAvatarUri(uri)
    }
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickAvatarUri(uri)
    }
    val launchAvatarPicker = {
        try {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: ActivityNotFoundException) {
            getContentLauncher.launch("image/*")
        }
    }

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
                    KpiBox(graduated.toString(), "已毕业", PoetryColors.Success, Modifier.weight(1f))
                    KpiBox(activeCount.toString(), "曲线巩固中", PoetryColors.Primary, Modifier.weight(1f))
                    KpiBox(learning.toString(), "初学进行中", PoetryColors.Warn, Modifier.weight(1f))
                }

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("近 30 天打卡热力图", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink2)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("少", fontSize = 10.sp, color = PoetryColors.Ink3)
                        HeatmapLegendDot(PoetryColors.Heatmap0, PoetryColors.Heatmap0Border)
                        HeatmapLegendDot(PoetryColors.Heatmap1, PoetryColors.Heatmap1Border)
                        HeatmapLegendDot(PoetryColors.Heatmap2, PoetryColors.Heatmap2Border)
                        HeatmapLegendDot(PoetryColors.Heatmap3, PoetryColors.Heatmap3Border)
                        HeatmapLegendDot(PoetryColors.Heatmap4, PoetryColors.Heatmap4Border)
                        Text("多", fontSize = 10.sp, color = PoetryColors.Ink3)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                val heatmapDays = uiState.heatmap30Days
                var selectedDateIso by rememberSaveable { mutableStateOf<String?>(null) }
                val selectedDay = remember(heatmapDays, selectedDateIso) {
                    heatmapDays.find { it.date.toString() == selectedDateIso } ?: heatmapDays.lastOrNull()
                }

                if (heatmapDays.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (row in 0..1) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (col in 0..14) {
                                    val idx = row * 15 + col
                                    val day = heatmapDays.getOrNull(idx)
                                    if (day != null) {
                                        val (fillColor, baseBorder) = heatmapColorsForCount(day.totalCount)
                                        val isSelected = selectedDay?.date == day.date
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(1f)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(fillColor)
                                                .border(
                                                    width = if (isSelected) 2.dp else 1.dp,
                                                    color = if (isSelected) PoetryColors.Warn else baseBorder,
                                                    shape = RoundedCornerShape(6.dp)
                                                )
                                                .clickable { selectedDateIso = day.date.toString() }
                                        )
                                    } else {
                                        Spacer(modifier = Modifier.weight(1f).aspectRatio(1f))
                                    }
                                }
                            }
                        }
                    }

                    if (selectedDay != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        HeatmapDetailCard(day = selectedDay, isToday = selectedDay.date == uiState.todayLogicalDate)
                    }
                }
            }

            // 重点难诗与易错句榜
            val leeches = uiState.leechPoems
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

        // 右侧：孩子资料 + 艾宾浩斯纯天级设置 + 阿里云服务器登录与同步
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
            // 孩子资料卡片（头像相册选图 + 名称编辑 + 同步状态提示）
            val nicknameValidation = remember(nicknameInput) { ChildProfileValidator.validate(nicknameInput) }
            val cleanedLen = remember(nicknameInput) {
                val trimmed = nicknameInput.replace(Regex("\\p{Cc}+"), "").trim()
                trimmed.codePointCount(0, trimmed.length)
            }
            val nicknameChangedAndValid = nicknameValidation is NicknameValidation.Valid &&
                nicknameValidation.normalized != s.childNickname

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(PoetryColors.PaperBg)
                    .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("孩子资料", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                    val pendingProfileSync = s.profileDirty || s.avatarDirty
                    StatusTag(
                        text = if (pendingProfileSync) "待同步云端" else "本地已保存",
                        bgColor = if (pendingProfileSync) PoetryColors.WarnSoft else PoetryColors.PrimarySoft,
                        textColor = if (pendingProfileSync) Color(0xFFB86B11) else PoetryColors.PrimaryDark
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(66.dp)
                                .clickable { launchAvatarPicker() }
                        ) {
                            ChildAvatar(
                                avatarLocalPath = s.avatarLocalPath,
                                nickname = s.childNickname,
                                size = 64.dp,
                                borderColor = PoetryColors.GoldWarm
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(PoetryColors.ParentCta)
                                    .border(1.5.dp, Color.White, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoCamera,
                                    contentDescription = "更换头像",
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = launchAvatarPicker,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("从相册选图", fontSize = 11.sp)
                        }
                        if (s.avatarLocalPath != null) {
                            TextButton(
                                onClick = onResetAvatar,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("恢复默认", fontSize = 11.sp, color = PoetryColors.Ink2)
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = nicknameInput,
                            onValueChange = { nicknameInput = it },
                            label = { Text("孩子名称（$cleanedLen/${ChildProfileValidator.MAX_CODE_POINTS}）", fontSize = 11.sp) },
                            isError = nicknameValidation is NicknameValidation.Invalid,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (nicknameValidation is NicknameValidation.Invalid) {
                            Text(
                                text = nicknameValidation.errorMessage,
                                fontSize = 11.sp,
                                color = PoetryColors.Rescue
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("首页问候语与云端同步共用此名称", fontSize = 11.sp, color = PoetryColors.Ink3)
                            Button(
                                onClick = { onUpdateChildNickname(nicknameInput) },
                                enabled = nicknameChangedAndValid,
                                colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text("保存名称", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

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
                        .clickable { onUpdateSyncedSettings { it.copy(targetRetention = 0.93) } }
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
                        .clickable { onUpdateSyncedSettings { it.copy(targetRetention = 0.90) } }
                        .padding(12.dp)
                ) {
                    Text("🌿 轻松模式 (90%)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("间隔更宽 · 减负防倦怠", fontSize = 11.sp, color = PoetryColors.Ink2)
                }
            }

            // 每日复习上限滑块（拖动仅更新本地状态，松手时落库）
            var sliderCap by remember(s.dailyReviewCap) { mutableStateOf(s.dailyReviewCap.toFloat()) }
            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("每日建议复习上限", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("${sliderCap.roundToInt()} 首/天", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Primary)
                }
                Slider(
                    value = sliderCap,
                    onValueChange = { sliderCap = it },
                    onValueChangeFinished = {
                        val target = sliderCap.roundToInt()
                        if (target != s.dailyReviewCap) {
                            onUpdateSyncedSettings { it.copy(dailyReviewCap = target) }
                        }
                    },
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
                    onCheckedChange = { checked -> onUpdateSyncedSettings { it.copy(showPinyinByDefault = checked) } }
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
                    onCheckedChange = { enabled -> onUpdateSyncedSettings { it.copy(parentLockEnabled = enabled) } }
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
                    onCheckedChange = { slow -> onUpdateSyncedSettings { it.copy(ttsSpeed = if (slow) 0.82f else 1.0f) } }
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
                val trimmedUrl = serverUrlInput.trim().trimEnd('/')
                val isUrlValid = trimmedUrl.startsWith("http://") || trimmedUrl.startsWith("https://")
                val hasUnsavedUrl = trimmedUrl != s.serverBaseUrl
                val pendingValidUrl = if (hasUnsavedUrl && isUrlValid) trimmedUrl else null

                OutlinedTextField(
                    value = serverUrlInput,
                    onValueChange = { serverUrlInput = it },
                    label = { Text("服务器地址（支持 HTTP / HTTPS）", fontSize = 11.sp) },
                    isError = serverUrlInput.isNotBlank() && !isUrlValid,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (serverUrlInput.isNotBlank() && !isUrlValid) {
                    Text(
                        text = "请输入以 http:// 或 https:// 开头的有效地址",
                        fontSize = 11.sp,
                        color = PoetryColors.Rescue
                    )
                }
                if (hasUnsavedUrl || trimmedUrl != BuildConfig.DEFAULT_SERVER_BASE_URL) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hasUnsavedUrl) {
                            OutlinedButton(
                                onClick = { onUpdateServerBaseUrl(trimmedUrl) },
                                enabled = isUrlValid
                            ) {
                                Text("保存地址", fontSize = 12.sp)
                            }
                        }
                        if (trimmedUrl != BuildConfig.DEFAULT_SERVER_BASE_URL) {
                            TextButton(
                                onClick = {
                                    serverUrlInput = BuildConfig.DEFAULT_SERVER_BASE_URL
                                    onUpdateServerBaseUrl(BuildConfig.DEFAULT_SERVER_BASE_URL)
                                }
                            ) {
                                Text("恢复默认", fontSize = 12.sp, color = PoetryColors.PrimaryDark)
                            }
                        }
                    }
                }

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
                            onClick = { onCloudLogin(emailInput, pwdInput, false, pendingValidUrl) },
                            enabled = emailInput.isNotBlank() && pwdInput.length >= 6 && isUrlValid,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary)
                        ) {
                            Text("登录同步")
                        }
                        OutlinedButton(
                            onClick = { onCloudLogin(emailInput, pwdInput, true, pendingValidUrl) },
                            enabled = emailInput.isNotBlank() && pwdInput.length >= 6 && isUrlValid,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("新注册")
                        }
                    }
                } else {
                    Text("当前账号：$cloudEmail", fontSize = 12.sp, color = PoetryColors.Ink)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onSyncNow(pendingValidUrl) },
                            enabled = !syncing && isUrlValid,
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

private fun heatmapColorsForCount(count: Int): Pair<Color, Color> = when {
    count <= 0 -> PoetryColors.Heatmap0 to PoetryColors.Heatmap0Border
    count == 1 -> PoetryColors.Heatmap1 to PoetryColors.Heatmap1Border
    count <= 3 -> PoetryColors.Heatmap2 to PoetryColors.Heatmap2Border
    count <= 5 -> PoetryColors.Heatmap3 to PoetryColors.Heatmap3Border
    else -> PoetryColors.Heatmap4 to PoetryColors.Heatmap4Border
}

@Composable
private fun HeatmapLegendDot(fill: Color, border: Color) {
    Box(
        modifier = Modifier
            .size(12.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(fill)
            .border(1.dp, border, RoundedCornerShape(3.dp))
    )
}

@Composable
private fun HeatmapDetailCard(day: HeatmapDayDetail, isToday: Boolean) {
    val dateHeader = if (isToday) "${day.date}（今天）" else day.date.toString()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PoetryColors.PaperBg)
            .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (day.totalCount == 0) {
            Text(
                text = "$dateHeader · 当日暂无有效打卡记录",
                fontSize = 12.sp,
                color = PoetryColors.Ink3
            )
        } else {
            val parts = buildList {
                if (day.readPracticeCount > 0) add("熟读 ${day.readPracticeCount}")
                if (day.formalReviewCount > 0) add("复习 ${day.formalReviewCount}")
            }.joinToString(" · ")
            Text(
                text = "$dateHeader · 有效打卡 ${day.totalCount} 次（$parts）",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = PoetryColors.Ink
            )
            if (day.poemTitles.isNotEmpty()) {
                val preview = day.poemTitles.take(5).joinToString("") { "《$it》" }
                val suffix = if (day.poemTitles.size > 5) " 等共 ${day.poemTitles.size} 首" else ""
                Text(
                    text = "涉及古诗：$preview$suffix",
                    fontSize = 11.sp,
                    color = PoetryColors.Ink2
                )
            }
        }
    }
}
