package cn.falimora.poetry.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.core.pinyin.PinyinHelper
import cn.falimora.poetry.data.local.IndexedPresetPoem
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.data.local.PresetPoem
import cn.falimora.poetry.ui.home.StatusTag
import cn.falimora.poetry.ui.theme.PoetryColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(
    presets: List<IndexedPresetPoem>,
    existingPoems: List<PoemEntity>,
    onImportPreset: (PresetPoem, Boolean) -> Unit,
    onOpenExisting: (String) -> Unit,
    onSaveCustom: (String, String?, String?, List<String>, List<List<String>>, String?, List<String>, Boolean) -> Unit
) {
    var mode by remember { mutableStateOf(0) } // 0 = 斗半匠75+80预置词库, 1 = 自由录入新古诗

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 顶部双模式切换条
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ModeSwitchTab("📚 斗半匠 75+80 预置词库（155首）", mode == 0) { mode = 0 }
                ModeSwitchTab("✍️ 自由录入新古诗", mode == 1) { mode = 1 }
            }
            Text(
                text = "100% 覆盖小学课本 113 首 · 按需加入初学，不打扰每日待办",
                fontSize = 12.sp,
                color = PoetryColors.Ink3
            )
        }

        if (mode == 0) {
            PresetCatalogPane(
                presets = presets,
                existingPoems = existingPoems,
                onImportPreset = onImportPreset,
                onOpenExisting = onOpenExisting
            )
        } else {
            FreeEditorPane(onSaveCustom = onSaveCustom)
        }
    }
}

@Composable
private fun ModeSwitchTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) PoetryColors.Primary else PoetryColors.CardBg)
            .border(1.dp, if (selected) PoetryColors.Primary else PoetryColors.Border, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else PoetryColors.Ink2,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetCatalogPane(
    presets: List<IndexedPresetPoem>,
    existingPoems: List<PoemEntity>,
    onImportPreset: (PresetPoem, Boolean) -> Unit,
    onOpenExisting: (String) -> Unit
) {
    var filter by remember { mutableStateOf("ALL") } // ALL / P1 / P2 / TB113
    var query by remember { mutableStateOf("") }
    var selectedCode by remember { mutableStateOf(presets.firstOrNull()?.poem?.presetCode) }

    val importedCodes = remember(existingPoems) { existingPoems.mapNotNull { it.presetCode }.toSet() }
    val filtered = remember(presets, filter, query) {
        val kw = query.trim().lowercase()
        presets.filter { item ->
            val p = item.poem
            val matchFilter = when (filter) {
                "P1" -> p.part == "必背75首"
                "P2" -> p.part == "拓展80首"
                "TB113" -> p.inTextbook113
                else -> true
            }
            val matchQuery = kw.isEmpty() || item.searchKey.contains(kw)
            matchFilter && matchQuery
        }
    }
    val selectedPreset = remember(filtered, selectedCode) {
        (filtered.find { it.poem.presetCode == selectedCode } ?: filtered.firstOrNull())?.poem
    }
    val previewScrollState = rememberScrollState()
    LaunchedEffect(selectedPreset?.presetCode) {
        previewScrollState.scrollTo(0)
    }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // 左栏：词库检索与列表
        Column(
            modifier = Modifier
                .weight(1.05f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(PoetryColors.CardBg)
                .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                .padding(16.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索诗名、作者或诗句...", fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChipBtn("全部 155", filter == "ALL") { filter = "ALL" }
                FilterChipBtn("必背 75", filter == "P1") { filter = "P1" }
                FilterChipBtn("拓展 80", filter == "P2") { filter = "P2" }
                FilterChipBtn("课内 113", filter == "TB113") { filter = "TB113" }
            }
            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.poem.presetCode }) { item ->
                    val p = item.poem
                    val isImported = p.presetCode in importedCodes
                    val isSelected = p.presetCode == selectedPreset?.presetCode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) PoetryColors.PrimarySoft else PoetryColors.PaperBg)
                            .border(1.dp, if (isSelected) PoetryColors.Primary else PoetryColors.BorderSoft, RoundedCornerShape(12.dp))
                            .clickable { selectedCode = p.presetCode }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${p.order}.", fontSize = 12.sp, color = PoetryColors.Ink3)
                                Text(p.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                                Text("${p.dynasty}·${p.author}", fontSize = 12.sp, color = PoetryColors.Ink2)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (p.inTextbook113) {
                                StatusTag("课内", PoetryColors.WarnSoft, Color(0xFFB86B11))
                            }
                            if (isImported) {
                                StatusTag("已加入", PoetryColors.SuccessSoft, PoetryColors.Success)
                            }
                        }
                    }
                }
            }
        }

        // 右栏：选中词库诗的宣纸拼音预览 + 一键加入初学
        Column(
            modifier = Modifier
                .weight(1.1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFFFFFDF7), Color(0xFFF9F2E4))))
                .border(2.dp, Color(0xFFE5D9C3), RoundedCornerShape(20.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            if (selectedPreset == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (presets.isEmpty()) "正在加载 155 首预置词库..." else "没有匹配的古诗",
                        color = PoetryColors.Ink3
                    )
                }
            } else {
                val alreadyIn = selectedPreset.presetCode in importedCodes
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(previewScrollState),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusTag("${selectedPreset.part} · #${selectedPreset.order}", PoetryColors.PrimarySoft, PoetryColors.PrimaryDark)
                        if (selectedPreset.inTextbook113) {
                            StatusTag("小学语文课本 113 首", PoetryColors.WarnSoft, Color(0xFFB86B11))
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(selectedPreset.title, fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, color = PoetryColors.Ink)
                    Text("〔${selectedPreset.dynasty}〕${selectedPreset.author}", fontSize = 14.sp, color = PoetryColors.Ink2)
                    Spacer(modifier = Modifier.height(16.dp))

                    selectedPreset.contentLines.forEachIndexed { li, line ->
                        val pys = selectedPreset.pinyinLines.getOrNull(li).orEmpty()
                        Row(
                            modifier = Modifier.padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            line.forEachIndexed { ci, ch ->
                                val py = pys.getOrNull(ci).orEmpty()
                                Column(
                                    modifier = Modifier.padding(horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(if (py.isBlank()) " " else py, fontSize = 11.sp, color = PoetryColors.Pinyin)
                                    Text(ch.toString(), fontSize = 24.sp, fontFamily = FontFamily.Serif, color = PoetryColors.Ink)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(PoetryColors.CardBg)
                            .border(1.dp, PoetryColors.BorderSoft, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Text("📖 诗意：${selectedPreset.translation}", fontSize = 13.sp, color = PoetryColors.Ink2, lineHeight = 20.sp)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                val existingEntity = existingPoems.find { it.presetCode == selectedPreset.presetCode }
                if (alreadyIn && existingEntity != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(PoetryColors.SuccessSoft)
                                .border(1.dp, Color(0xFFBFE6CC), RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("✓ 已在学习计划中", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Success)
                        }
                        Button(
                            onClick = { onOpenExisting(existingEntity.id) },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary)
                        ) {
                            Text("📖 立即去背这首", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    Button(
                        onClick = { onImportPreset(selectedPreset, false) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary)
                    ) {
                        Text("✨ 加入学习计划（留在当前页连选）", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FreeEditorPane(
    onSaveCustom: (String, String?, String?, List<String>, List<List<String>>, String?, List<String>, Boolean) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var dynasty by remember { mutableStateOf("唐") }
    var author by remember { mutableStateOf("") }
    var rawContent by remember { mutableStateOf("") }
    var translation by remember { mutableStateOf("") }
    var tag by remember { mutableStateOf("自由拓展") }

    // 记录家长点击多音字修改后的读音覆盖
    val polyOverrides = remember { mutableStateMapOf<String, String>() }
    var activePopoverKey by remember { mutableStateOf<String?>(null) }

    val indexReady by PinyinHelper.indexReady.collectAsState()
    val lines = remember(rawContent) {
        rawContent.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
    }
    val autoPinyins = remember(lines, indexReady) { PinyinHelper.annotateLines(lines) }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // 左侧表单
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(PoetryColors.CardBg)
                .border(1.dp, PoetryColors.Border, RoundedCornerShape(20.dp))
                .padding(18.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("录入自由古诗", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                OutlinedButton(
                    onClick = {
                        title = "山行"
                        dynasty = "唐"
                        author = "杜牧"
                        rawContent = "远上寒山石径斜，\n白云生处有人家。\n停车坐爱枫林晚，\n霜叶红于二月花。"
                        polyOverrides.clear()
                    }
                ) {
                    Text("填入示例", fontSize = 12.sp)
                }
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("古诗题目 *") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = dynasty,
                    onValueChange = { dynasty = it },
                    label = { Text("朝代") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text("作者") },
                    singleLine = true,
                    modifier = Modifier.weight(1.4f)
                )
            }
            OutlinedTextField(
                value = rawContent,
                onValueChange = {
                    rawContent = it
                    polyOverrides.clear()
                },
                label = { Text("古诗正文 *（每句一行，右侧实时注音）") },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = translation,
                onValueChange = { translation = it },
                label = { Text("诗意 / 助记（选填）") },
                maxLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = tag,
                onValueChange = { tag = it },
                label = { Text("自由标签（如 写景 / 李白 / 自由拓展）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 右侧宣纸实时注音预览 + 多音字气泡校正
        Column(
            modifier = Modifier
                .weight(1.08f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFFFFFDF7), Color(0xFFF9F2E4))))
                .border(2.dp, Color(0xFFE5D9C3), RoundedCornerShape(20.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("宣纸实时注音预览", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = PoetryColors.Ink)
                    StatusTag("轻点橙色多音字可改读音", PoetryColors.WarnSoft, Color(0xFFB86B11))
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(title.ifBlank { "未命名古诗" }, fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
                Text(
                    text = listOfNotNull(dynasty.takeIf { it.isNotBlank() }?.let { "〔$it〕" }, author.takeIf { it.isNotBlank() }).joinToString(""),
                    fontSize = 14.sp,
                    color = PoetryColors.Ink2
                )
                Spacer(modifier = Modifier.height(16.dp))

                lines.forEachIndexed { li, line ->
                    val autoLine = autoPinyins.getOrNull(li).orEmpty()
                    FlowRow(
                        modifier = Modifier.padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        line.forEachIndexed { ci, ch ->
                            val key = "$li-$ci"
                            val candidates = PinyinHelper.getCandidates(ch)
                            val py = polyOverrides[key] ?: autoLine.getOrNull(ci).orEmpty()
                            val isPoly = candidates != null

                            Box {
                                Column(
                                    modifier = Modifier
                                        .padding(horizontal = 2.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (isPoly) PoetryColors.WarnSoft.copy(alpha = 0.7f) else Color.Transparent)
                                        .clickable(enabled = isPoly) { activePopoverKey = key }
                                        .padding(horizontal = 3.dp, vertical = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(if (py.isBlank()) " " else py, fontSize = 12.sp, color = if (isPoly) Color(0xFFB86B11) else PoetryColors.Pinyin)
                                    Text(ch.toString(), fontSize = 26.sp, fontFamily = FontFamily.Serif, color = PoetryColors.Ink)
                                }

                                if (isPoly && activePopoverKey == key && candidates != null) {
                                    DropdownMenu(
                                        expanded = true,
                                        onDismissRequest = { activePopoverKey = null }
                                    ) {
                                        candidates.forEach { opt ->
                                            DropdownMenuItem(
                                                text = { Text("$ch  →  $opt", fontWeight = if (opt == py) FontWeight.Bold else FontWeight.Normal) },
                                                onClick = {
                                                    polyOverrides[key] = opt
                                                    activePopoverKey = null
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        if (title.isBlank() || lines.isEmpty()) return@Button
                        val finalPinyins = lines.mapIndexed { li, line ->
                            val autoLine = autoPinyins.getOrNull(li).orEmpty()
                            line.mapIndexed { ci, _ ->
                                polyOverrides["$li-$ci"] ?: autoLine.getOrNull(ci).orEmpty()
                            }
                        }
                        val tagList = tag.split(" ", "/", "、", ",").map { it.trim() }.filter { it.isNotEmpty() }
                        onSaveCustom(title, dynasty, author, lines, finalPinyins, translation, tagList, false)
                        title = ""
                        rawContent = ""
                        translation = ""
                        polyOverrides.clear()
                    },
                    enabled = title.isNotBlank() && lines.isNotEmpty(),
                    modifier = Modifier
                        .weight(1.3f)
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.Primary)
                ) {
                    Text("✨ 保存加入初学", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = {
                        if (title.isBlank() || lines.isEmpty()) return@OutlinedButton
                        val finalPinyins = lines.mapIndexed { li, line ->
                            val autoLine = autoPinyins.getOrNull(li).orEmpty()
                            line.mapIndexed { ci, _ ->
                                polyOverrides["$li-$ci"] ?: autoLine.getOrNull(ci).orEmpty()
                            }
                        }
                        val tagList = tag.split(" ", "/", "、", ",").map { it.trim() }.filter { it.isNotEmpty() }
                        onSaveCustom(title, dynasty, author, lines, finalPinyins, translation, tagList, true)
                    },
                    enabled = title.isNotBlank() && lines.isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("保存并去背", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun FilterChipBtn(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(if (selected) PoetryColors.Ink else PoetryColors.PaperBg)
            .border(1.dp, if (selected) PoetryColors.Ink else PoetryColors.Border, RoundedCornerShape(99.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp)
    ) {
        Text(label, fontSize = 12.sp, color = if (selected) Color.White else PoetryColors.Ink2, fontWeight = FontWeight.SemiBold)
    }
}
