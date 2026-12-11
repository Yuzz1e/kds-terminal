package jp.omnibits.kdsterminal.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 既存の「模擬店 注文管理端末」に合わせた業務端末の配色 */
object Palette {
    val Navy = Color(0xFF1C2D5A)
    val NavyDark = Color(0xFF14213F)
    val Page = Color(0xFFE3E9F1)
    val Panel = Color(0xFFCBD5E1)
    val PanelBorder = Color(0xFF9AA8BC)
    val Ink = Color(0xFF1B1F27)
    val Muted = Color(0xFF5B6472)
    val White = Color.White
    val Green = Color(0xFF2E8B3E)
    val GreenLight = Color(0xFF7ED47F)
    val Red = Color(0xFFD9342B)
    val Yellow = Color(0xFFF2C811)
    val Blue = Color(0xFF2F6FD6)
    val WaitWarn = Color(0xFFFFF1A8)
    val WaitLate = Color(0xFFFFC2BD)
    val Selected = Color(0xFF2F6FD6)
}

enum class ButtonTone { Normal, Primary, Go, Danger }

/** 既存アプリと同じ、角丸の大きな業務ボタン */
@Composable
fun TermButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tone: ButtonTone = ButtonTone.Normal,
    fontSize: TextUnit = 20.sp,
    minHeight: Dp = 56.dp,
    padding: PaddingValues = PaddingValues(horizontal = 18.dp),
    onClick: () -> Unit,
) {
    val (top, bottom, fg, edge) = when {
        !enabled -> Quad(Color(0xFFE2E6EC), Color(0xFFD6DBE2), Color(0xFFA3AAB5), Color(0xFFC3C9D2))
        tone == ButtonTone.Primary -> Quad(Color(0xFF4C8BEA), Palette.Blue, Color.White, Color(0xFF1E4FA0))
        tone == ButtonTone.Go -> Quad(Palette.GreenLight, Color(0xFF4DB357), Color(0xFF0E3B14), Color(0xFF2F7A36))
        tone == ButtonTone.Danger -> Quad(Color(0xFFF06A60), Palette.Red, Color.White, Color(0xFF9A1E17))
        else -> Quad(Color.White, Color(0xFFDDE3EA), Palette.Ink, Palette.PanelBorder)
    }
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = minHeight)
            .clip(RoundedCornerShape(6.dp))
            .background(Brush.verticalGradient(listOf(top, bottom)))
            .border(BorderStroke(1.5.dp, edge), RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(padding),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = fontSize, fontWeight = FontWeight.Bold)
    }
}

private data class Quad(val a: Color, val b: Color, val c: Color, val d: Color)

/** 見出しの紺ラベル（「調理中」「接続設定」など） */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(3.dp))
            .background(Palette.Navy)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Text(text, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

/** ヘッダの状態チップ（サーバ接続・プリンタ） */
@Composable
fun StatusChip(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(color)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, color = Color.White, fontSize = 15.sp)
    }
}
