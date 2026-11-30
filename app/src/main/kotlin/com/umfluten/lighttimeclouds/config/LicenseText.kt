package com.umfluten.lighttimeclouds.config

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink

/**
 * A piece of the license page, read from the Markdown of LICENSE.md and THIRD_PARTY_NOTICES.md:
 * only what those files use (headings, paragraphs, list items, links, inline code and fenced
 * license texts).
 */
internal sealed interface LicenseBlock {
    data class Heading(val level: Int, val text: String) : LicenseBlock

    /** Running text with inline Markdown; see [inlineMarkdown]. */
    data class Paragraph(val text: String) : LicenseBlock

    /** A list item, with inline Markdown like [Paragraph]. */
    data class Item(val text: String) : LicenseBlock

    /** A license text, as paragraphs of lines; see [reflow]. */
    data class LicenseText(val paragraphs: List<List<String>>) : LicenseBlock
}

internal fun parseLicenseMarkdown(markdown: String): List<LicenseBlock> {
    val blocks = mutableListOf<LicenseBlock>()
    val lines = markdown.lines()
    val text = mutableListOf<String>()
    var isItem = false
    fun flush() {
        if (text.isNotEmpty()) {
            val joined = text.joinToString(" ")
            blocks += if (isItem) LicenseBlock.Item(joined) else LicenseBlock.Paragraph(joined)
        }
        text.clear()
        isItem = false
    }
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        when {
            line.startsWith("```") -> {
                flush()
                val end = (i + 1 until lines.size).firstOrNull { lines[it].startsWith("```") } ?: lines.size
                blocks += LicenseBlock.LicenseText(reflow(lines.subList(i + 1, end)))
                i = end
            }
            line.startsWith("#") -> {
                flush()
                val level = line.takeWhile { it == '#' }.length
                blocks += LicenseBlock.Heading(level, line.drop(level).trim())
            }
            line.isBlank() -> flush()
            line.startsWith("- ") -> {
                flush()
                isItem = true
                text += line.drop(2).trim()
            }
            else -> text += line.trim()
        }
        i++
    }
    flush()
    return blocks
}

/**
 * Joins the hard-wrapped lines of a license text, so it wraps to the screen: blank lines separate
 * paragraphs, list items (`1.`, `*`, `(a)`) start a new line, and copyright lines and centered
 * lines (a title) stay on their own.
 */
internal fun reflow(lines: List<String>): List<List<String>> {
    val paragraphs = mutableListOf<List<String>>()
    var paragraph = mutableListOf<String>()
    var canContinue = false
    for (line in lines) {
        val text = line.trim()
        if (text.isEmpty()) {
            if (paragraph.isNotEmpty()) paragraphs += paragraph
            paragraph = mutableListOf()
            canContinue = false
            continue
        }
        val alone = line.length - line.trimStart().length >= CENTERED_INDENT || text.startsWith("Copyright")
        if (canContinue && !alone && !LIST_MARKER.containsMatchIn(text)) {
            paragraph[paragraph.lastIndex] += " $text"
        } else {
            paragraph += text
        }
        canContinue = !alone
    }
    if (paragraph.isNotEmpty()) paragraphs += paragraph
    return paragraphs
}

/** Indentation from which a line of a license text counts as centered. */
private const val CENTERED_INDENT = 10

private val LIST_MARKER = Regex("""^(\d+\.|[*-]|\([a-z0-9]+\))\s""")

/**
 * [text] without its Markdown: links to the web become tappable in [linkStyles], links within the
 * repository plain text (the app has no files to open), and inline code loses its backticks.
 */
internal fun inlineMarkdown(text: String, linkStyles: TextLinkStyles? = null): AnnotatedString =
    buildAnnotatedString {
        var last = 0
        for (match in INLINE.findAll(text)) {
            append(text, last, match.range.first)
            val (label, url, code) = match.destructured
            when {
                code.isNotEmpty() -> append(code)
                url.startsWith("https://") -> withLink(LinkAnnotation.Url(url, linkStyles)) { append(label) }
                else -> append(label)
            }
            last = match.range.last + 1
        }
        append(text, last, text.length)
    }

private val INLINE = Regex("""\[([^\]]+)]\(([^)\s]+)\)|`([^`]+)`""")
