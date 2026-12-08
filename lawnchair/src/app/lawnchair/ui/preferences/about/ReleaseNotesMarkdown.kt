package app.lawnchair.ui.preferences.about

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

private sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class BulletItem(val indentLevel: Int, val text: String) : MarkdownBlock
    data class NumberedItem(val number: String, val indentLevel: Int, val text: String) : MarkdownBlock
    data class Blockquote(val text: String) : MarkdownBlock
    data class CodeBlock(val code: String) : MarkdownBlock
    data object Divider : MarkdownBlock
}

@Composable
fun ReleaseNotesMarkdown(
    markdown: String,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val codeFg = MaterialTheme.colorScheme.onSurface
    val bodyColor = MaterialTheme.colorScheme.onSurface
    val secondaryColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is MarkdownBlock.Heading -> {
                    if (index > 0) {
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge
                        2 -> MaterialTheme.typography.titleMedium
                        3 -> MaterialTheme.typography.titleSmall
                        else -> MaterialTheme.typography.labelLarge
                    }
                    Text(
                        text = buildInlineMarkdown(block.text, primaryColor, codeBg, codeFg),
                        style = style,
                        fontWeight = FontWeight.SemiBold,
                        color = bodyColor,
                    )
                }

                is MarkdownBlock.Paragraph -> {
                    Text(
                        text = buildInlineMarkdown(block.text, primaryColor, codeBg, codeFg),
                        style = MaterialTheme.typography.bodyMedium,
                        color = bodyColor,
                    )
                }

                is MarkdownBlock.BulletItem -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.indentLevel * 16).dp),
                    ) {
                        Text(
                            text = if (block.indentLevel == 0) "•" else "◦",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = primaryColor,
                            modifier = Modifier.width(16.dp),
                        )
                        Text(
                            text = buildInlineMarkdown(block.text, primaryColor, codeBg, codeFg),
                            style = MaterialTheme.typography.bodyMedium,
                            color = bodyColor,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                is MarkdownBlock.NumberedItem -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.indentLevel * 16).dp),
                    ) {
                        Text(
                            text = "${block.number}.",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = primaryColor,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text(
                            text = buildInlineMarkdown(block.text, primaryColor, codeBg, codeFg),
                            style = MaterialTheme.typography.bodyMedium,
                            color = bodyColor,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                is MarkdownBlock.Blockquote -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(2.dp))
                                .background(primaryColor),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = buildInlineMarkdown(block.text, primaryColor, codeBg, codeFg),
                            style = MaterialTheme.typography.bodyMedium,
                            color = secondaryColor,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                is MarkdownBlock.CodeBlock -> {
                    Surface(
                        color = codeBg,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = block.code,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = codeFg,
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp),
                        )
                    }
                }

                MarkdownBlock.Divider -> {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
        }
    }
}

private fun parseMarkdownBlocks(markdown: String): List<MarkdownBlock> {
    val result = mutableListOf<MarkdownBlock>()
    val lines = markdown.replace("\r\n", "\n").lines()
    var i = 0
    val paragraphBuffer = StringBuilder()

    fun flushParagraph() {
        val text = paragraphBuffer.toString().trim()
        if (text.isNotEmpty()) {
            result.add(MarkdownBlock.Paragraph(text))
        }
        paragraphBuffer.clear()
    }

    while (i < lines.size) {
        val rawLine = lines[i]
        val trimmed = rawLine.trim()

        if (trimmed.isEmpty()) {
            flushParagraph()
            i++
            continue
        }

        if (trimmed.startsWith("```")) {
            flushParagraph()
            val codeLines = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                codeLines.add(lines[i])
                i++
            }
            if (i < lines.size) i++
            result.add(MarkdownBlock.CodeBlock(codeLines.joinToString("\n")))
            continue
        }

        if (DIVIDER_REGEX.matches(trimmed)) {
            flushParagraph()
            result.add(MarkdownBlock.Divider)
            i++
            continue
        }

        val headingMatch = HEADING_REGEX.matchEntire(trimmed)
        if (headingMatch != null) {
            flushParagraph()
            val level = headingMatch.groupValues[1].length
            val text = headingMatch.groupValues[2].trim()
            result.add(MarkdownBlock.Heading(level, text))
            i++
            continue
        }

        if (trimmed.startsWith(">")) {
            flushParagraph()
            val quoteLines = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                quoteLines.add(lines[i].trim().removePrefix(">").trim())
                i++
            }
            result.add(MarkdownBlock.Blockquote(quoteLines.joinToString("\n")))
            continue
        }

        val bulletMatch = BULLET_REGEX.matchEntire(rawLine)
        if (bulletMatch != null) {
            flushParagraph()
            val indentSpaces = bulletMatch.groupValues[1].length
            val text = bulletMatch.groupValues[2].trim()
            result.add(MarkdownBlock.BulletItem((indentSpaces / 2).coerceAtMost(3), text))
            i++
            continue
        }

        val numberedMatch = NUMBERED_REGEX.matchEntire(rawLine)
        if (numberedMatch != null) {
            flushParagraph()
            val indentSpaces = numberedMatch.groupValues[1].length
            val number = numberedMatch.groupValues[2]
            val text = numberedMatch.groupValues[3].trim()
            result.add(MarkdownBlock.NumberedItem(number, (indentSpaces / 2).coerceAtMost(3), text))
            i++
            continue
        }

        if (paragraphBuffer.isNotEmpty()) {
            paragraphBuffer.append(' ')
        }
        paragraphBuffer.append(trimmed)
        i++
    }

    flushParagraph()
    return result
}

private fun buildInlineMarkdown(
    text: String,
    linkColor: Color,
    codeBackground: Color,
    codeForeground: Color,
): AnnotatedString = buildAnnotatedString {
    var index = 0
    while (index < text.length) {
        val linkMatch = INLINE_LINK_REGEX.matchAt(text, index)
        if (linkMatch != null) {
            val label = linkMatch.groupValues[1]
            val url = linkMatch.groupValues[2]
            pushLink(
                LinkAnnotation.Url(
                    url = url,
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline,
                        ),
                    ),
                ),
            )
            append(label)
            pop()
            index = linkMatch.range.last + 1
            continue
        }

        if (text[index] == '`') {
            val end = text.indexOf('`', index + 1)
            if (end > index + 1) {
                pushStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = codeBackground,
                        color = codeForeground,
                    ),
                )
                append(" ${text.substring(index + 1, end)} ")
                pop()
                index = end + 1
                continue
            }
        }

        if (text.startsWith("**", index) || text.startsWith("__", index)) {
            val delimiter = text.substring(index, index + 2)
            val end = text.indexOf(delimiter, index + 2)
            if (end > index + 2) {
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                append(buildInlineMarkdown(text.substring(index + 2, end), linkColor, codeBackground, codeForeground))
                pop()
                index = end + 2
                continue
            }
        }

        if (text.startsWith("~~", index)) {
            val end = text.indexOf("~~", index + 2)
            if (end > index + 2) {
                pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                append(buildInlineMarkdown(text.substring(index + 2, end), linkColor, codeBackground, codeForeground))
                pop()
                index = end + 2
                continue
            }
        }

        if ((text[index] == '*' || text[index] == '_') &&
            (index == 0 || !text[index - 1].isLetterOrDigit())
        ) {
            val delimiter = text[index]
            val end = text.indexOf(delimiter, index + 1)
            if (end > index + 1 && !text[index + 1].isWhitespace()) {
                pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                append(buildInlineMarkdown(text.substring(index + 1, end), linkColor, codeBackground, codeForeground))
                pop()
                index = end + 1
                continue
            }
        }

        append(text[index])
        index++
    }
}

private val HEADING_REGEX = Regex("^(#{1,4})\\s+(.+)$")
private val BULLET_REGEX = Regex("^(\\s*)[-*•]\\s+(.+)$")
private val NUMBERED_REGEX = Regex("^(\\s*)(\\d+)\\.\\s+(.+)$")
private val DIVIDER_REGEX = Regex("^([-*_])\\1{2,}$")
private val INLINE_LINK_REGEX = Regex("\\[([^\\]]+)]\\((https?://[^)]+)\\)")
