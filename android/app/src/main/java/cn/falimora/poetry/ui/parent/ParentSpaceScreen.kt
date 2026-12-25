package cn.falimora.poetry.ui.parent

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.IndexedPresetPoem
import cn.falimora.poetry.data.local.PresetPoem
import cn.falimora.poetry.ui.ParentSubTab
import cn.falimora.poetry.ui.PoetryUiState
import cn.falimora.poetry.ui.editor.EditorScreen
import cn.falimora.poetry.ui.library.LibraryScreen
import cn.falimora.poetry.ui.schedule.FutureScheduleScreen
import cn.falimora.poetry.ui.stats.StatsScreen
import cn.falimora.poetry.ui.theme.PoetryColors

@Composable
fun ParentSpaceScreen(
    parentSubTab: ParentSubTab,
    uiState: PoetryUiState,
    presets: List<IndexedPresetPoem>,
    cloudEmail: String?,
    syncing: Boolean,
    archiveFocusPoemId: String? = null,
    onSelectSubTab: (ParentSubTab) -> Unit,
    onOpenArchiveForPoem: (String) -> Unit = {},
    onConsumedArchiveFocusPoem: () -> Unit = {},
    onLockAndExit: () -> Unit,
    onImportPreset: (PresetPoem, Boolean) -> Unit,
    onSaveCustom: (String, String?, String?, List<String>, List<List<String>>, String?, List<String>, Boolean) -> Unit,
    onOpenRecite: (String) -> Unit,
    onUndoLast: (String) -> Unit,
    onTogglePause: (String) -> Unit,
    onDelete: (String) -> Unit,
    onUpdateSyncedSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onUpdateChildNickname: (String) -> Unit,
    onPickAvatarUri: (Uri) -> Unit,
    onResetAvatar: () -> Unit,
    onUpdateServerBaseUrl: (String) -> Unit,
    onCloudLogin: (String, String, Boolean, String?) -> Unit,
    onCloudLogout: () -> Unit,
    onSyncNow: (String?) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .horizontalScroll(rememberScrollState())
                    .clip(RoundedCornerShape(99.dp))
                    .background(PoetryColors.ParentSubNavBg)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ParentSubTab.entries.forEach { sub ->
                    val selected = sub == parentSubTab
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(
                                if (selected) PoetryColors.ParentSubNavActiveBg else Color.Transparent
                            )
                            .clickable { onSelectSubTab(sub) }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = sub.label,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) {
                                PoetryColors.ParentSubNavActiveText
                            } else {
                                PoetryColors.ParentSubNavText
                            }
                        )
                    }
                }
            }
            OutlinedButton(onClick = onLockAndExit) {
                Text("← 返回孩子视图", color = PoetryColors.ParentInk)
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (parentSubTab) {
                ParentSubTab.EDITOR -> {
                    EditorScreen(
                        presets = presets,
                        existingPoems = uiState.poems,
                        onImportPreset = onImportPreset,
                        onOpenExisting = onOpenRecite,
                        onSaveCustom = onSaveCustom
                    )
                }

                ParentSubTab.SCHEDULE -> {
                    FutureScheduleScreen(
                        uiState = uiState,
                        onGoEditor = { onSelectSubTab(ParentSubTab.EDITOR) },
                        onOpenRecite = onOpenRecite,
                        onOpenArchive = onOpenArchiveForPoem,
                        onTogglePause = onTogglePause
                    )
                }

                ParentSubTab.ARCHIVE -> {
                    LibraryScreen(
                        poems = uiState.poems,
                        logs = uiState.validLogs,
                        settings = uiState.settings,
                        forecast7Days = uiState.forecast7Days,
                        leechPoems = uiState.leechPoems,
                        focusPoemId = archiveFocusPoemId,
                        onConsumedFocusPoem = onConsumedArchiveFocusPoem,
                        onOpenRecite = onOpenRecite,
                        onUndoLast = onUndoLast,
                        onTogglePause = onTogglePause,
                        onDelete = onDelete
                    )
                }

                ParentSubTab.SETTINGS -> {
                    StatsScreen(
                        uiState = uiState,
                        cloudEmail = cloudEmail,
                        syncing = syncing,
                        onUpdateSyncedSettings = onUpdateSyncedSettings,
                        onUpdateChildNickname = onUpdateChildNickname,
                        onPickAvatarUri = onPickAvatarUri,
                        onResetAvatar = onResetAvatar,
                        onUpdateServerBaseUrl = onUpdateServerBaseUrl,
                        onCloudLogin = onCloudLogin,
                        onCloudLogout = onCloudLogout,
                        onSyncNow = onSyncNow
                    )
                }
            }
        }
    }
}
