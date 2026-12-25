package cn.falimora.poetry.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.falimora.poetry.ui.theme.PoetryColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private object ChildAvatarBitmapCache {
    @Volatile
    private var entry: Pair<String, ImageBitmap>? = null

    fun get(path: String?): ImageBitmap? {
        if (path.isNullOrBlank()) return null
        val cur = entry
        return if (cur != null && cur.first == path) cur.second else null
    }

    fun put(path: String, bitmap: ImageBitmap) {
        entry = path to bitmap
    }
}

@Composable
fun ChildAvatar(
    avatarLocalPath: String?,
    nickname: String,
    size: Dp,
    borderColor: Color = PoetryColors.GoldLight,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val initialCached = ChildAvatarBitmapCache.get(avatarLocalPath)
    val bitmap by produceState<ImageBitmap?>(initialValue = initialCached, key1 = avatarLocalPath) {
        if (avatarLocalPath.isNullOrBlank()) {
            value = null
            return@produceState
        }
        val hit = ChildAvatarBitmapCache.get(avatarLocalPath)
        if (hit != null) {
            value = hit
            return@produceState
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val root = File(context.filesDir, "avatars").canonicalFile
                val file = File(context.filesDir, avatarLocalPath).canonicalFile
                if (!file.path.startsWith(root.path + File.separator) || !file.isFile) {
                    return@runCatching null
                }
                BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
            }.getOrNull()
        }
        if (loaded != null) {
            ChildAvatarBitmapCache.put(avatarLocalPath, loaded)
        }
        value = loaded
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    listOf(PoetryColors.NavMid, PoetryColors.NavTop)
                )
            )
            .border(2.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        val currentBmp = bitmap
        if (currentBmp != null) {
            Image(
                bitmap = currentBmp,
                contentDescription = "${nickname}的头像",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val initialChar = nickname.trim().firstOrNull()?.toString()
            if (!initialChar.isNullOrBlank()) {
                Text(
                    text = initialChar,
                    fontFamily = FontFamily.Serif,
                    fontSize = (size.value * 0.42f).sp,
                    fontWeight = FontWeight.Bold,
                    color = PoetryColors.GoldLight
                )
            } else {
                NezhaLotusIcon(size = size * 0.56f)
            }
        }
    }
}
