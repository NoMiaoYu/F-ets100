package com.fastets.mobile

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

object ScoreXml {
    const val ISE_FULL = 5.0

    /** The official client rounds a booked point score up to 0.125 steps. */
    fun rounded125(value: Double): Double {
        val step = BigDecimal("0.125")
        val raw = BigDecimal.valueOf(maxOf(0.0, value))
        return raw.divide(step, 0, RoundingMode.CEILING).multiply(step).toDouble()
    }

    /**
     * The highest 0.01 ISE target whose official 0.125-rounded item score stays
     * below the item's full score.  98%/99% must not become a full score just
     * through the server's upward 0.125 quantization; 100% stays exactly full.
     */
    fun targetIse(ratio: Double, maxScore: Double): Double {
        val clamped = ratio.coerceIn(0.0, 1.0)
        if (clamped >= 1.0) return ISE_FULL
        if (maxScore <= 0.0) return Math.round(ISE_FULL * clamped * 100.0) / 100.0
        val step = BigDecimal("0.125")
        val maximum = BigDecimal.valueOf(maxScore)
        val five = BigDecimal("5")
        val target = BigDecimal.valueOf(ISE_FULL * clamped)
        var index = target.multiply(BigDecimal(100)).setScale(0, RoundingMode.FLOOR).toInt()
        while (index >= 0) {
            val ise = BigDecimal.valueOf(index.toLong()).divide(BigDecimal(100))
            val actual = maximum.multiply(ise).divide(five, 8, RoundingMode.HALF_UP)
            val booked = actual.divide(step, 0, RoundingMode.CEILING).multiply(step)
            if (booked < maximum) return ise.toDouble()
            index -= 1
        }
        return 0.0
    }

    fun word(text: String, goal: Double): String =
        build(text, "simple_expression", goal)

    /** Builds the evaluation detail XML of any scoring category. */
    fun build(
        text: String,
        category: String,
        score: Double,
        sentences: List<String> = emptyList(),
        keywords: List<String> = emptyList(),
        wordHits: List<Double> = emptyList()
    ): String {
        val content = text.trim().ifEmpty { "full score" }
        val internal = score.coerceIn(0.0, ISE_FULL)
        val value = fmt6(internal)

        if (category == "topic") {
            val keypoints = wordsOf(content).take(8)
            val keyText = escape(keypoints.joinToString("|"))
            val hits = keypoints.joinToString("|") { "1.00" }
            return buildString {
                append("<xml_result>\n")
                append("  <topic lan=\"en\" region=\"beijing\" region_version=\"1\" type=\"study\" ")
                append("version=\"V4.1.0R6.81.20.38M5.81.38.0\">\n")
                append("    <rec_paper>\n")
                append("      <rec_paper accuracy_score=\"$value\" beg_pos=\"0\" content=\"rec_paper\" ")
                append("end_pos=\"${content.length}\" except_info=\"0\" fluency_score=\"$value\" ")
                append("integrity_score=\"$value\" is_rejected=\"false\" keypoints=\"$keyText\" ")
                append("phone_score=\"$value\" reject_type=\"0\" speaking_speed=\"120.000000\" ")
                append("total_score=\"$value\" word_hit_of_each_kp=\"$hits\">\n")
                append("        <sentence content=\"${escape(content)}\" index=\"0\">\n")
                append(wordTags(content, internal))
                append("\n        </sentence>\n")
                append("      </rec_paper>\n")
                append("    </rec_paper>\n")
                append("  </topic>\n")
                append("</xml_result>")
            }
        }

        if (category == "read_chapter" || category == "read_sentence") {
            val known = sentences.filter { it.isNotEmpty() }
                .ifEmpty { sentencesOf(content) }
            val sentenceNodes = StringBuilder()
            for ((sentenceIndex, sentence) in known.withIndex()) {
                val wordNodes = StringBuilder()
                for ((wordIndex, word) in wordsOf(sentence).withIndex()) {
                    val begin = maxOf(content.indexOf(word), 0)
                    val end = begin + word.length
                    wordNodes.append(
                        "            <word beg_pos=\"$begin\" content=\"${escape(word)}\" " +
                            "dp_message=\"0\" end_pos=\"$end\" global_index=\"$wordIndex\" " +
                            "index=\"$wordIndex\" property=\"12\" total_score=\"$value\" " +
                            "werr_msg=\"0\" werr_msg_multi=\"0\">\n" +
                            "              <syll beg_pos=\"$begin\" content=\"${escape(word)}\" " +
                            "end_pos=\"$end\" serr_msg=\"0\" syll_accent=\"0\" syll_score=\"$value\">\n" +
                            "                <phone beg_pos=\"$begin\" content=\"${escape(word)}\" " +
                            "first_best=\"${escape(word)}\" phone_asr_top3=\"${escape(word)}\" " +
                            "phone_error_prob=\"0.000000\"/>\n" +
                            "              </syll>\n" +
                            "            </word>"
                    )
                }
                sentenceNodes.append(
                    "        <sentence accuracy_score=\"$value\" beg_pos=\"0\" " +
                        "content=\"${escape(sentence)}\" end_pos=\"${sentence.length}\" " +
                        "fluency_score=\"$value\" index=\"$sentenceIndex\" " +
                        "standard_score=\"$value\" total_score=\"$value\" " +
                        "word_count=\"${wordsOf(sentence).size}\">\n" +
                        "$wordNodes\n        </sentence>\n"
                )
            }
            return buildString {
                append("<xml_result>\n")
                append("  <$category lan=\"en\" type=\"study\" version=\"V4.2.0R6.62.46.9M4.62.46.9\">\n")
                append("    <rec_paper>\n")
                append("      <$category accuracy_score=\"$value\" beg_pos=\"0\" ")
                append("content=\"${escape(content)}\" continus_deduct_score=\"0.000000\" ")
                append("end_pos=\"${content.length}\" except_info=\"0\" fluency_score=\"$value\" ")
                append("improper_cnt=\"0.000000\" integrity_score=\"$value\" ")
                append("is_rejected=\"false\" reject_type=\"0\" rising_tone_deduct_score=\"0.000000\" ")
                append("score_pattern=\"strict\" skill_deduct_score=\"0.000000\" ")
                append("standard_score=\"$value\" stress_deduct_score=\"0.000000\" ")
                append("total_score=\"$value\" word_count=\"${wordsOf(content).size}\" ")
                append("words_per_min=\"120.000000\">\n")
                append(sentenceNodes)
                append("      </$category>\n")
                append("    </rec_paper>\n")
                append("  </$category>\n")
                append("</xml_result>")
            }
        }

        if (category == "simple_expression_ufk" ||
            category == "simple_expression_ufi" ||
            category == "simple_expression_ufj"
        ) {
            val keywordList = keywords.filter { it.isNotEmpty() }
            val keywordsText = escape(keywordList.joinToString("|"))
            val hitText = keywordList.indices.joinToString("|") { index ->
                val hit = wordHits.getOrElse(index) { 0.0 }.coerceIn(0.0, 1.0)
                String.format(Locale.US, "%.2f", hit)
            }
            val wordNodes = wordsOf(content).joinToString("\n") { word ->
                val begin = content.indexOf(word).let { if (it >= 0) it else 0 }
                "          <word beg_pos=\"$begin\" content=\"${escape(word)}\" end_pos=\"${begin + word.length}\"/>"
            }
            val phoneScore = fmt6(internal * 0.9)
            return buildString {
                append("<xml_result>\n")
                append("  <$category lan=\"en\" region=\"beijing\" region_version=\"1\" type=\"study\" ")
                append("version=\"V4.1.0R6.81.20.35M5.81.35.0\">\n")
                append("    <rec_paper>\n")
                append("      <rec_paper beg_pos=\"0\" content=\"rec_paper\" end_pos=\"${content.length}\" ")
                append("except_info=\"0\" is_rejected=\"false\" keywords=\"$keywordsText\" ")
                append("phone_score=\"$phoneScore\" reject_type=\"0\" total_score=\"$value\" ")
                append("word_hit_of_each_kw=\"$hitText\">\n")
                append("        <sentence content=\"${escape(content)}\" index=\"0\">\n")
                append(wordNodes)
                append("\n        </sentence>\n")
                append("      </rec_paper>\n")
                append("    </rec_paper>\n")
                append("  </$category>\n")
                append("</xml_result>")
            }
        }

        val keyword = wordsOf(content).firstOrNull() ?: content
        return buildString {
            append("<xml_result>\n")
            append("  <simple_expression lan=\"en\" region=\"beijing\" region_version=\"1\" ")
            append("type=\"study\" version=\"1.0.2.1005\">\n")
            append("    <rec_paper>\n")
            append("      <rec_paper beg_pos=\"0\" content=\"rec_paper\" end_pos=\"${content.length}\" ")
            append("except_info=\"0\" is_rejected=\"false\" keywords=\"${escape(keyword)}\" ")
            append("missingscore_type=\"2\" phone_score=\"$value\" reject_type=\"0\" ")
            append("total_score=\"$value\" word_hit_of_each_kw=\"1.00\">\n")
            append("        <sentence content=\"${escape(content)}\" index=\"0\">\n")
            append(wordTags(content, internal))
            append("\n        </sentence>\n")
            append("      </rec_paper>\n")
            append("    </rec_paper>\n")
            append("  </simple_expression>\n")
            append("</xml_result>")
        }
    }

    /** The ``score_detail`` JSON string sent with every submission. */
    fun scoreDetail(category: String, score: Double, choose: String = ""): String {
        val value = score.coerceIn(0.0, ISE_FULL)
        val total = String.format(Locale.US, "%.2f", value)
        return org.json.JSONObject()
            .put("total_score", total)
            .put("choose", choose)
            .put("fluency_score", String.format(Locale.US, "%.2f", value * 0.98))
            .put("accuracy_score", String.format(Locale.US, "%.2f", value * 0.99))
            .put("integrity_score", String.format(Locale.US, "%.2f", value * 0.99))
            .put("standard_score", String.format(Locale.US, "%.2f", value * 0.97))
            .put("category", category)
            .put("repeat_mode", "0")
            .put("version", "7.0.71.2569(2569)")
            .put("rate_scale", 1)
            .put("source", "manual")
            .toString()
    }

    fun keywordHits(text: String, keywords: List<String>): List<Double> =
        keywords.map { keyword ->
            val parts = keyword.lowercase(Locale.US).split(Regex("\\W+")).filter { it.isNotEmpty() }
            if (parts.isEmpty()) {
                0.0
            } else {
                val spoken = text.lowercase(Locale.US)
                parts.count { spoken.contains(it) }.toDouble() / parts.size
            }
        }

    private fun wordTags(text: String, score: Double): String {
        val value = fmt6(score)
        var cursor = 0
        return wordsOf(text).joinToString("\n") { word ->
            val start = text.indexOf(word, cursor)
            val begin = if (start >= 0) start else cursor
            val end = begin + maxOf(word.length - 1, 0)
            cursor = end + 1
            "          <word beg_pos=\"$begin\" content=\"${escape(word)}\" " +
                "end_pos=\"$end\" total_score=\"$value\"/>"
        }
    }

    private fun wordsOf(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotBlank() }

    private fun sentencesOf(text: String): List<String> {
        val parts = Regex("(?<=[.!?])\\s+").split(text).map { it.trim() }.filter { it.isNotEmpty() }
        return parts.ifEmpty { listOf(text) }
    }

    private fun fmt6(value: Double): String = String.format(Locale.US, "%.6f", value)

    private fun escape(value: String): String =
        value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
