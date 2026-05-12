package com.musup.summary

import io.micronaut.http.HttpResponse
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Post
import org.slf4j.LoggerFactory
import java.time.Instant

@Controller("/jobs")
class SummaryController(
    private val config: SummaryConfig,
    private val messageRepository: WhatsappMessageRepository,
    private val promptBuilder: PromptBuilder,
    private val openAiClient: OpenAiClient,
    private val telegramClient: TelegramClient
) {

    private val log = LoggerFactory.getLogger(SummaryController::class.java)

    @Post("/whatsapp-summary")
    fun runDigest(): HttpResponse<Map<String, Any>> {
        if (config.chatJids.isEmpty()) {
            log.warn("CHAT_JIDS is empty, returning 400")
            return HttpResponse.badRequest(
                mapOf("error" to "CHAT_JIDS is empty")
            )
        }

        val now = Instant.now()
        val from = now.minusSeconds(config.digestWindowHours * 60 * 60)
        val fromTs = from.epochSecond

        log.info("Loading messages from {} to {} for {} chats", from, now, config.chatJids.size)
        val messages = messageRepository.loadMessages(fromTs)

        if (messages.isEmpty()) {
            log.info("No messages found in the time window")
            val text = "За последние ${config.digestWindowHours} часа в выбранных WhatsApp-чатах новых сообщений нет."
            telegramClient.sendMessage(text)

            return HttpResponse.ok(
                mapOf(
                    "status" to "no_messages",
                    "messages" to 0,
                    "from" to from.toString(),
                    "to" to now.toString()
                )
            )
        }

        log.info("Found {} messages, generating summary", messages.size)
        val prompt = promptBuilder.buildPrompt(messages, from, now)
        val summary = openAiClient.summarize(prompt)
        telegramClient.sendMessage(summary)

        log.info("Summary sent to Telegram ({} messages processed)", messages.size)
        return HttpResponse.ok(
            mapOf(
                "status" to "ok",
                "messages" to messages.size,
                "from" to from.toString(),
                "to" to now.toString()
            )
        )
    }
}
