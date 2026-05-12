package com.musup.summary

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import jakarta.inject.Singleton
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import org.slf4j.LoggerFactory

@Singleton
open class OpenAiClient(private val config: SummaryConfig) {

    private val log = LoggerFactory.getLogger(OpenAiClient::class.java)
    private val mapper = jacksonObjectMapper()
    private val httpClient = HttpClient.newHttpClient()

    fun summarize(prompt: String): String {
        log.debug("Sending prompt to OpenAI (model={}), prompt length={}", config.openaiModel, prompt.length)
        val body = mapper.writeValueAsString(
            mapOf(
                "model" to config.openaiModel,
                "input" to listOf(
                    mapOf(
                        "role" to "user",
                        "content" to prompt
                    )
                ),

                // Important for GPT-5-mini:
                // avoid spending too many output tokens on reasoning
                "reasoning" to mapOf(
                    "effort" to "minimal"
                ),

                // Keep answer compact for Telegram summary
                "text" to mapOf(
                    "verbosity" to "low"
                ),

                // 1200 was too low: model spent all tokens on reasoning
                "max_output_tokens" to 2500,

                // No need to store these private summaries on OpenAI side
                "store" to false
            )
        )

        val request = HttpRequest.newBuilder()
            .uri(URI.create("https://api.openai.com/v1/responses"))
            .header("Authorization", "Bearer ${config.openaiApiKey}")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()

        val response = httpClient.send(request, BodyHandlers.ofString())

        if (response.statusCode() !in 200..299) {
            log.error("OpenAI API failed: status={}", response.statusCode())
            throw IllegalStateException(
                "OpenAI API failed: status=${response.statusCode()}, body=${response.body()}"
            )
        }

        val json = mapper.readTree(response.body())

        val status = json.get("status")?.asText()
        val incompleteReason = json
            .get("incomplete_details")
            ?.get("reason")
            ?.asText()

        if (status == "incomplete") {
            log.error("OpenAI response incomplete: reason={}", incompleteReason)
            throw IllegalStateException(
                "OpenAI response incomplete: reason=$incompleteReason, body=${response.body()}"
            )
        }

        val text = extractText(json)

        if (text.isBlank()) {
            log.error("OpenAI response does not contain text")
            throw IllegalStateException(
                "OpenAI response does not contain text: ${response.body()}"
            )
        }

        log.info("OpenAI response received, length={}", text.length)
        return text
    }

    private fun extractText(json: JsonNode): String {
        // Some Responses API responses expose a convenience field
        val direct = json.get("output_text")?.asText()
        if (!direct.isNullOrBlank()) return direct.trim()

        val pieces = mutableListOf<String>()

        val output = json.get("output")
        if (output != null && output.isArray) {
            for (item in output) {
                val content = item.get("content")

                if (content != null && content.isArray) {
                    for (contentItem in content) {
                        // Common Responses API shape:
                        // output[].content[].text
                        val text = contentItem.get("text")?.asText()
                        if (!text.isNullOrBlank()) {
                            pieces += text
                        }

                        // Defensive fallback for possible alternative shape:
                        // output[].content[].value
                        val value = contentItem.get("value")?.asText()
                        if (!value.isNullOrBlank()) {
                            pieces += value
                        }
                    }
                }

                val itemText = item.get("text")?.asText()
                if (!itemText.isNullOrBlank()) {
                    pieces += itemText
                }
            }
        }

        return pieces.joinToString("\n").trim()
    }
}