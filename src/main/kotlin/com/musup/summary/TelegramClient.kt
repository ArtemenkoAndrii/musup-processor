package com.musup.summary

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import jakarta.inject.Singleton
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import org.slf4j.LoggerFactory

@Singleton
open class TelegramClient(private val config: SummaryConfig) {

    private val log = LoggerFactory.getLogger(TelegramClient::class.java)
    private val mapper = jacksonObjectMapper()
    private val httpClient = HttpClient.newHttpClient()

    fun sendMessage(text: String) {
        val chunks = splitForTelegram(text, maxLength = 3900)
        log.info("Sending {} chunk(s) to Telegram", chunks.size)

        for (chunk in chunks) {
            val body = mapper.writeValueAsString(
                mapOf(
                    "chat_id" to config.telegramChatId,
                    "text" to chunk,
                    "parse_mode" to "HTML",
                    "disable_web_page_preview" to true
                )
            )

            val request = HttpRequest.newBuilder()
                .uri(URI.create("https://api.telegram.org/bot${config.telegramBotToken}/sendMessage"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()

            val response = httpClient.send(request, BodyHandlers.ofString())

            if (response.statusCode() !in 200..299) {
                log.error("Telegram API failed: status={}", response.statusCode())
                throw IllegalStateException(
                    "Telegram API failed: status=${response.statusCode()}, body=${response.body()}"
                )
            }
        }
    }

    private fun splitForTelegram(text: String, maxLength: Int): List<String> {
        if (text.length <= maxLength) {
            return listOf(text)
        }

        val chunks = mutableListOf<String>()
        var remaining = text.trim()

        while (remaining.length > maxLength) {
            val splitIndex = findSafeSplitIndex(remaining, maxLength)

            val chunk = remaining.substring(0, splitIndex).trim()
            if (chunk.isNotBlank()) {
                chunks += chunk
            }

            remaining = remaining.substring(splitIndex).trim()
        }

        if (remaining.isNotBlank()) {
            chunks += remaining
        }

        return chunks
    }

    private fun findSafeSplitIndex(text: String, maxLength: Int): Int {
        val candidate = text.substring(0, maxLength)

        // Prefer splitting between chat sections / paragraphs
        val paragraphBreak = candidate.lastIndexOf("\n\n")
        if (paragraphBreak > maxLength * 0.5) {
            return paragraphBreak
        }

        // Then prefer splitting on line break
        val lineBreak = candidate.lastIndexOf("\n")
        if (lineBreak > maxLength * 0.5) {
            return lineBreak
        }

        // Then split on sentence end
        val sentenceEnd = listOf(
            candidate.lastIndexOf(". "),
            candidate.lastIndexOf("! "),
            candidate.lastIndexOf("? ")
        ).maxOrNull() ?: -1

        if (sentenceEnd > maxLength * 0.5) {
            return sentenceEnd + 1
        }

        // Fallback: hard split
        return maxLength
    }
}
