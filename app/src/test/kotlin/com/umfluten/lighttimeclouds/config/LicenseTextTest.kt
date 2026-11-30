package com.umfluten.lighttimeclouds.config

import androidx.compose.ui.text.LinkAnnotation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LicenseTextTest {

    @Test
    fun `markdown splits into headings, joined paragraphs, list items and license texts`() {
        val markdown = """
            # Notices

            First line
            second line.

            - One item
              wrapped.
            - Two

            ```
            Copyright (c) 2025 Someone

            Permission is granted
            to everyone.
            ```
        """.trimIndent()
        assertEquals(
            listOf(
                LicenseBlock.Heading(1, "Notices"),
                LicenseBlock.Paragraph("First line second line."),
                LicenseBlock.Item("One item wrapped."),
                LicenseBlock.Item("Two"),
                LicenseBlock.LicenseText(
                    listOf(listOf("Copyright (c) 2025 Someone"), listOf("Permission is granted to everyone.")),
                ),
            ),
            parseLicenseMarkdown(markdown),
        )
    }

    @Test
    fun `license texts keep list items, copyright lines and centered titles on their own lines`() {
        val text = """
                                 Apache License
                           Version 2.0, January 2004

            Copyright (c) 2017 Someone
            All rights reserved.

            1. Redistributions must retain
               the notice.
            2. Redistributions in binary form
            must reproduce it.
                * A bullet
            continued.
        """.trimIndent().lines()
        assertEquals(
            listOf(
                listOf("Apache License", "Version 2.0, January 2004"),
                listOf("Copyright (c) 2017 Someone", "All rights reserved."),
                listOf(
                    "1. Redistributions must retain the notice.",
                    "2. Redistributions in binary form must reproduce it.",
                    "* A bullet continued.",
                ),
            ),
            reflow(text),
        )
    }

    @Test
    fun `web links become tappable, links into the repository and inline code plain text`() {
        val text = inlineMarkdown("See [Horizon](https://github.com/dnlzro/horizon), [the license](LICENSE.md) and `androidx.*`.")
        assertEquals("See Horizon, the license and androidx.*.", text.text)
        val links = text.getLinkAnnotations(0, text.length)
        assertEquals(1, links.size)
        assertEquals("https://github.com/dnlzro/horizon", (links.single().item as LinkAnnotation.Url).url)
        assertEquals("Horizon", text.text.substring(links.single().start, links.single().end))
    }

    @Test
    fun `the shipped notices leave no markdown behind`() {
        val blocks = parseLicenseMarkdown(File("../THIRD_PARTY_NOTICES.md").readText())
        assertTrue(LicenseBlock.Heading(2, "Libraries") in blocks)
        val shown = blocks.joinToString("\n") { block ->
            when (block) {
                is LicenseBlock.Heading -> block.text
                is LicenseBlock.Paragraph -> inlineMarkdown(block.text).text
                is LicenseBlock.Item -> inlineMarkdown(block.text).text
                is LicenseBlock.LicenseText -> block.paragraphs.flatten().joinToString("\n")
            }
        }
        for (markup in listOf("```", "](", "`", "#")) assertFalse(markup, markup in shown)
        assertTrue("END OF TERMS AND CONDITIONS" in shown)
    }
}
