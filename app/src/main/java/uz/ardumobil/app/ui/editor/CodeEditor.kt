package uz.ardumobil.app.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uz.ardumobil.app.ui.theme.CodeColors
import uz.ardumobil.app.ui.theme.LocalCodeColors

/**
 * Qator raqamli, rangli, gorizontal aylantiriladigan kod muharriri.
 * Qator raqamlari va matn bir xil shrift/qator balandligida - tekis turadi.
 */
@Composable
fun CodeEditor(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    fontSize: Int,
    errorLines: Set<Int>,
    jump: JumpTo?,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCodeColors.current
    val style = remember(fontSize, colors) {
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = fontSize.sp,
            lineHeight = (fontSize * 1.45f).sp,
            color = colors.text,
        )
    }
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    val density = LocalDensity.current
    val lineHeightPx = with(density) { (fontSize * 1.45f).sp.toPx() }
    var viewportHeight by remember { mutableIntStateOf(0) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }

    val lineCount = remember(value.text) { value.text.count { it == '\n' } + 1 }
    val numbers = remember(lineCount) { (1..lineCount).joinToString("\n") }
    val transformation = remember(colors, errorLines) { SyntaxTransformation(colors, errorLines) }

    // xatoga sakrash
    LaunchedEffect(jump?.seq) {
        val j = jump ?: return@LaunchedEffect
        val target = ((j.line - 3).coerceAtLeast(0) * lineHeightPx).toInt()
        vScroll.animateScrollTo(target)
    }
    // kursorni ko'rinadigan joyda ushlab turish
    LaunchedEffect(value.selection, layout, viewportHeight) {
        val l = layout ?: return@LaunchedEffect
        if (viewportHeight <= 0) return@LaunchedEffect
        val off = value.selection.end.coerceIn(0, value.text.length)
        val rect = runCatching { l.getCursorRect(off) }.getOrNull() ?: return@LaunchedEffect
        val top = rect.top.toInt()
        val bottom = rect.bottom.toInt()
        val margin = lineHeightPx.toInt()
        if (bottom + margin > vScroll.value + viewportHeight) {
            vScroll.scrollTo((bottom + margin - viewportHeight).coerceAtLeast(0))
        } else if (top < vScroll.value) {
            vScroll.scrollTo((top - margin).coerceAtLeast(0))
        }
    }

    Box(
        modifier
            .background(colors.background)
            .onSizeChanged { viewportHeight = it.height }
    ) {
        Row(Modifier.fillMaxSize().verticalScroll(vScroll)) {
            Text(
                text = numbers,
                style = style.copy(color = colors.gutterText, textAlign = TextAlign.End),
                modifier = Modifier
                    .background(colors.gutter)
                    .fillMaxHeight()
                    .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 120.dp),
            )
            Box(
                Modifier
                    .weight(1f)
                    .horizontalScroll(hScroll)
            ) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle = style,
                    cursorBrush = SolidColor(colors.keyword),
                    visualTransformation = transformation,
                    onTextLayout = { layout = it },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                    ),
                    modifier = Modifier
                        .defaultMinSize(minWidth = 600.dp)
                        .padding(start = 6.dp, end = 24.dp, top = 6.dp, bottom = 120.dp),
                )
            }
        }
    }
}

/** C++/Arduino sintaksis ranglari. Uzunlik o'zgarmaydi -> OffsetMapping.Identity. */
class SyntaxTransformation(private val c: CodeColors, private val errorLines: Set<Int>) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText =
        TransformedText(highlight(text.text, c, errorLines), OffsetMapping.Identity)

    override fun equals(other: Any?): Boolean =
        other is SyntaxTransformation && other.c == c && other.errorLines == errorLines

    override fun hashCode(): Int = c.hashCode() * 31 + errorLines.hashCode()
}

private val KEYWORDS = setOf(
    "if", "else", "for", "while", "do", "switch", "case", "default", "break", "continue", "return", "goto",
    "struct", "class", "union", "enum", "typedef", "using", "namespace", "public", "private", "protected",
    "static", "const", "volatile", "extern", "inline", "virtual", "template", "typename", "new", "delete",
    "sizeof", "operator", "this", "true", "false", "nullptr", "NULL", "constexpr", "register", "auto",
)
private val TYPES = setOf(
    "void", "int", "long", "short", "char", "float", "double", "bool", "boolean", "byte", "word", "unsigned", "signed",
    "uint8_t", "uint16_t", "uint32_t", "uint64_t", "int8_t", "int16_t", "int32_t", "int64_t", "size_t", "String",
)
private val CONSTANTS = setOf(
    "HIGH", "LOW", "INPUT", "OUTPUT", "INPUT_PULLUP", "LED_BUILTIN", "A0", "A1", "A2", "A3", "A4", "A5", "A6", "A7",
    "PI", "HEX", "DEC", "BIN", "OCT", "CHANGE", "RISING", "FALLING", "F_CPU",
)
private val FUNCTIONS = setOf(
    "setup", "loop", "pinMode", "digitalWrite", "digitalRead", "analogRead", "analogWrite", "analogReference",
    "delay", "delayMicroseconds", "millis", "micros", "tone", "noTone", "pulseIn", "shiftOut", "shiftIn",
    "attachInterrupt", "detachInterrupt", "interrupts", "noInterrupts", "map", "constrain", "min", "max", "abs",
    "random", "randomSeed", "Serial", "begin", "print", "println", "available", "read", "write", "F", "bitRead", "bitWrite",
)

fun highlight(src: String, c: CodeColors, errorLines: Set<Int>): AnnotatedString {
    val b = AnnotatedString.Builder(src)
    val n = src.length
    // xato qatorlari foni
    if (errorLines.isNotEmpty()) {
        var line = 1
        var start = 0
        for (i in 0..n) {
            if (i == n || src[i] == '\n') {
                if (line in errorLines) b.addStyle(SpanStyle(background = c.errorLine), start, i)
                line++
                start = i + 1
            }
        }
    }
    var i = 0
    var lineStart = true
    while (i < n) {
        val ch = src[i]
        when {
            ch == '\n' -> { lineStart = true; i++; continue }
            ch == ' ' || ch == '\t' -> { i++; continue }
            lineStart && ch == '#' -> {
                var j = i
                while (j < n && src[j] != '\n' && !(src[j] == '/' && j + 1 < n && (src[j + 1] == '/' || src[j + 1] == '*'))) j++
                b.addStyle(SpanStyle(color = c.preprocessor), i, j)
                i = j
            }
            ch == '/' && i + 1 < n && src[i + 1] == '/' -> {
                var j = i
                while (j < n && src[j] != '\n') j++
                b.addStyle(SpanStyle(color = c.comment, fontStyle = FontStyle.Italic), i, j)
                i = j
            }
            ch == '/' && i + 1 < n && src[i + 1] == '*' -> {
                val e = src.indexOf("*/", i + 2)
                val j = if (e < 0) n else e + 2
                b.addStyle(SpanStyle(color = c.comment, fontStyle = FontStyle.Italic), i, j)
                i = j
            }
            ch == '"' || ch == '\'' -> {
                var j = i + 1
                while (j < n && src[j] != ch && src[j] != '\n') { if (src[j] == '\\') j++; j++ }
                if (j < n && src[j] == ch) j++
                b.addStyle(SpanStyle(color = c.string), i, j.coerceAtMost(n))
                i = j
            }
            ch.isDigit() -> {
                var j = i
                while (j < n && (src[j].isLetterOrDigit() || src[j] == '.' || src[j] == '_')) j++
                b.addStyle(SpanStyle(color = c.number), i, j)
                i = j
            }
            ch.isLetter() || ch == '_' -> {
                var j = i
                while (j < n && (src[j].isLetterOrDigit() || src[j] == '_')) j++
                val w = src.substring(i, j)
                val st = when (w) {
                    in KEYWORDS -> SpanStyle(color = c.keyword, fontWeight = FontWeight.SemiBold)
                    in TYPES -> SpanStyle(color = c.type)
                    in CONSTANTS -> SpanStyle(color = c.constant)
                    in FUNCTIONS -> SpanStyle(color = c.function)
                    else -> null
                }
                if (st != null) b.addStyle(st, i, j)
                i = j
            }
            else -> i++
        }
        lineStart = false
    }
    return b.toAnnotatedString()
}
