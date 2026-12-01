package com.github.aashishvibhu.credentialmanagement.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodeParserTest {

    @Test
    fun `google two-column layout keeps the space inside each code`() {
        val pasted = """
            Backup verification codes
            vibhu15@gmail.com

            1. 4821 7730      6. 3359 0217
            2. 9013 5528      7. 8804 6623
            3. 2276 1094      8. 1178 4450
            4. 6650 3381      9. 5093 7781
            5. 7412 9906      10. 6627 1305

            Keep these backup codes somewhere safe but accessible.
            Generated: Oct 21, 2026
        """.trimIndent()

        val codes = BackupCodeParser.parse(pasted)

        assertEquals(10, codes.size)
        assertTrue(codes.containsAll(listOf("4821 7730", "3359 0217", "6627 1305")))
    }

    @Test
    fun `github list with dashes`() {
        val pasted = """
            GitHub recovery codes
            a1b2c-3d4e5
            f6g7h-8i9j0
            k1l2m-3n4o5
            p6q7r-8s9t0
        """.trimIndent()

        assertEquals(listOf("a1b2c-3d4e5", "f6g7h-8i9j0", "k1l2m-3n4o5", "p6q7r-8s9t0"), BackupCodeParser.parse(pasted))
    }

    @Test
    fun `comma and semicolon separated`() {
        assertEquals(
            listOf("aaaa1111", "bbbb2222", "cccc3333"),
            BackupCodeParser.parse("aaaa1111, bbbb2222; cccc3333")
        )
    }

    @Test
    fun `bulleted and lettered lists`() {
        val pasted = "• 11112222\n- 33334444\na) 55556666\n* 77778888"
        assertEquals(listOf("11112222", "33334444", "55556666", "77778888"), BackupCodeParser.parse(pasted))
    }

    @Test
    fun `a single code is kept`() {
        assertEquals(listOf("4821 7730"), BackupCodeParser.parse("4821 7730"))
    }

    @Test
    fun `a single all-letter recovery code is kept`() {
        assertEquals(listOf("ABCDE-FGHJK-LMNPQ"), BackupCodeParser.parse("ABCDE-FGHJK-LMNPQ"))
    }

    @Test
    fun `duplicates are removed ignoring case, spaces and dashes`() {
        assertEquals(listOf("ABCD-1234", "wxyz9876"), BackupCodeParser.parse("ABCD-1234\nabcd 1234\nwxyz9876"))
    }

    @Test
    fun `emails, sentences and short numbers are ignored`() {
        val pasted = "Codes for me@example.com:\n12345678\n87654321\n11223344\nPage 2"
        assertEquals(listOf("12345678", "87654321", "11223344"), BackupCodeParser.parse(pasted))
    }

    @Test
    fun `nothing code-like gives an empty list`() {
        assertTrue(BackupCodeParser.parse("Hello there, this is not a code list.").isEmpty())
    }

    @Test
    fun `caps the number of codes`() {
        val many = (1..80).joinToString("\n") { "code%04d".format(it) }
        assertEquals(BackupCodeParser.MAX_CODES, BackupCodeParser.parse(many).size)
    }
}
