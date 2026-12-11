package com.fastets.mobile

import java.util.Locale

object ScoreXml {
    fun word(text: String, goal: Double): String {
        val content = text.trim().ifEmpty { "full score" }
        val internal = goal.coerceIn(0.0, 5.0)
        val keyWord = wordsOf(content).firstOrNull() ?: content
        val tags = wordTags(content, internal)
        val value = String.format(Locale.US, "%.6f", internal)
        return buildString {
            append("<xml_result>\n")
            append(
                "  <simple_expression lan=\"en\" region=\"beijing\" region_version=\"1\" " +
                    "type=\"study\" version=\"1.0.2.1005\">\n"
            )
            append("    <rec_paper>\n")
            append(
                "      <rec_paper beg_pos=\"0\" content=\"rec_paper\" " +
                    "end_pos=\"${content.length}\" except_info=\"0\" is_rejected=\"false\" " +
                    "keywords=\"${escape(keyWord)}\" missingscore_type=\"2\" " +
                    "phone_score=\"$value\" reject_type=\"0\" total_score=\"$value\" " +
                    "word_hit_of_each_kw=\"1.00\">\n"
            )
            append("        <sentence content=\"${escape(content)}\" index=\"0\">\n")
            append(tags)
            append("\n        </sentence>\n")
            append("      </rec_paper>\n")
            append("    </rec_paper>\n")
            append("  </simple_expression>\n")
            append("</xml_result>")
        }
    }

    private fun wordTags(text: String, score: Double): String {
        val value = String.format(Locale.US, "%.6f", score)
        var cursor = 0
        val lines = mutableListOf<String>()
        for (word in wordsOf(text)) {
            val start = text.indexOf(word, cursor)
            val begin = if (start >= 0) start else cursor
            val end = begin + maxOf(word.length - 1, 0)
            cursor = end + 1
            lines.add(
                "          <word beg_pos=\"$begin\" content=\"${escape(word)}\" " +
                    "end_pos=\"$end\" total_score=\"$value\"/>"
            )
        }
        return lines.joinToString("\n")
    }

    private fun wordsOf(text: String): List<String> =
        text.split(Regex("\\s+")).filter { it.isNotBlank() }

    private fun escape(value: String): String =
        value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
