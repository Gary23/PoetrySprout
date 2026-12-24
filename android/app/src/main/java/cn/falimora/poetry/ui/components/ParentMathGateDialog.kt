package cn.falimora.poetry.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.ui.ParentMathChallenge
import cn.falimora.poetry.ui.theme.PoetryColors
import kotlinx.coroutines.delay

@Composable
fun ParentMathGateDialog(
    challenge: ParentMathChallenge,
    wrongAttempts: Int,
    cooldownUntilMs: Long,
    onSubmitAnswer: (Int) -> Boolean,
    onDismiss: () -> Unit
) {
    var inputText by rememberSaveable { mutableStateOf("") }
    var feedback by rememberSaveable { mutableStateOf<String?>(null) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val remainingSec = ((cooldownUntilMs - nowMs + 999L) / 1000L).coerceAtLeast(0L)
    val inCooldown = remainingSec > 0L

    LaunchedEffect(cooldownUntilMs) {
        while (System.currentTimeMillis() < cooldownUntilMs) {
            nowMs = System.currentTimeMillis()
            delay(500L)
        }
        nowMs = System.currentTimeMillis()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PoetryColors.ParentPanel,
        title = {
            Text(
                text = "🔒 请大人帮忙解锁家长空间",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = PoetryColors.ParentInk
            )
        },
        text = {
            Column(
                modifier = Modifier.width(320.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "防止宝贝误删古诗或修改复习规则",
                    fontSize = 12.sp,
                    color = PoetryColors.ParentInk2
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(PoetryColors.ParentBg)
                        .border(1.dp, PoetryColors.ParentBorder, RoundedCornerShape(14.dp))
                        .padding(vertical = 12.dp, horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "${challenge.left} × ${challenge.right} =",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = PoetryColors.PrimaryDark
                        )
                        Box(
                            modifier = Modifier
                                .width(86.dp)
                                .height(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(PoetryColors.ParentPanel)
                                .border(1.5.dp, PoetryColors.ParentFilterActive, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = inputText.ifEmpty { "?" },
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (inputText.isEmpty()) PoetryColors.ParentInk2 else PoetryColors.ParentInk
                            )
                        }
                    }
                }

                if (inCooldown) {
                    Text(
                        text = "连续答错多次，请 ${remainingSec} 秒后再试",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PoetryColors.Rescue,
                        textAlign = TextAlign.Center
                    )
                } else if (feedback != null) {
                    Text(
                        text = feedback!!,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PoetryColors.Rescue,
                        textAlign = TextAlign.Center
                    )
                } else if (wrongAttempts > 0) {
                    Text(
                        text = "已错 $wrongAttempts/3 次",
                        fontSize = 11.sp,
                        color = PoetryColors.Warn
                    )
                }

                // 横屏 3×4 大按键数字键盘
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("清空", "0", "⌫")
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            row.forEach { key ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (key == "清空" || key == "⌫") PoetryColors.BorderSoft else PoetryColors.PaperBg
                                        )
                                        .border(1.dp, PoetryColors.Border, RoundedCornerShape(10.dp))
                                        .clickable(enabled = !inCooldown) {
                                            feedback = null
                                            when (key) {
                                                "清空" -> inputText = ""
                                                "⌫" -> if (inputText.isNotEmpty()) inputText = inputText.dropLast(1)
                                                else -> if (inputText.length < 3) {
                                                    inputText = if (inputText == "0") key else inputText + key
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = key,
                                        fontSize = if (key == "清空") 13.sp else 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (inCooldown) PoetryColors.Ink3 else PoetryColors.Ink
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val value = inputText.toIntOrNull()
                    if (value == null) {
                        feedback = "请先输入答案"
                        return@Button
                    }
                    val ok = onSubmitAnswer(value)
                    if (!ok) {
                        inputText = ""
                        feedback = "答错啦，换一题再试哦"
                    }
                },
                enabled = !inCooldown && inputText.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = PoetryColors.ParentCta)
            ) {
                Text("确认解锁", color = PoetryColors.ParentCtaText, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("先不进了", color = PoetryColors.ParentInk2)
            }
        }
    )
}
