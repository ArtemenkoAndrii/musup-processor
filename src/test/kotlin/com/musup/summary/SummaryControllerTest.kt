package com.musup.summary

import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Replaces
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@MicronautTest
class SummaryControllerTest {

    @Inject
    @field:Client("/")
    lateinit var client: HttpClient

    @Inject
    lateinit var messageRepository: WhatsappMessageRepository

    @Inject
    lateinit var openAiClient: OpenAiClient

    @Inject
    lateinit var telegramClient: TelegramClient

    @Inject
    lateinit var config: SummaryConfig

    @BeforeEach
    fun setUp() {
        Mockito.reset(messageRepository, openAiClient, telegramClient, config)
        whenever(config.chatJids).thenReturn(listOf("chat1@s.whatsapp.net"))
        whenever(config.chatLabels).thenReturn(mapOf("chat1@s.whatsapp.net" to "Family Chat"))
        whenever(config.digestWindowHours).thenReturn(24L)
        whenever(config.openaiApiKey).thenReturn("test-api-key")
        whenever(config.openaiModel).thenReturn("gpt-5-mini")
        whenever(config.telegramBotToken).thenReturn("test-bot-token")
        whenever(config.telegramChatId).thenReturn("test-chat-id")
    }

    @Factory
    class TestMocks {

        @Singleton
        @Replaces(SummaryConfig::class)
        fun mockConfig(): SummaryConfig {
            val mock = Mockito.mock(SummaryConfig::class.java)
            whenever(mock.chatJids).thenReturn(listOf("chat1@s.whatsapp.net"))
            whenever(mock.chatLabels).thenReturn(mapOf("chat1@s.whatsapp.net" to "Family Chat"))
            whenever(mock.digestWindowHours).thenReturn(24L)
            whenever(mock.openaiApiKey).thenReturn("test-api-key")
            whenever(mock.openaiModel).thenReturn("gpt-5-mini")
            whenever(mock.telegramBotToken).thenReturn("test-bot-token")
            whenever(mock.telegramChatId).thenReturn("test-chat-id")
            whenever(mock.gcpProjectId).thenReturn("test-project")
            whenever(mock.firestoreDatabaseId).thenReturn("test-db")
            whenever(mock.collectionName).thenReturn("whatsapp_messages")
            return mock
        }

        @Singleton
        @Replaces(WhatsappMessageRepository::class)
        fun mockMessageRepository(): WhatsappMessageRepository {
            return Mockito.mock(WhatsappMessageRepository::class.java)
        }

        @Singleton
        @Replaces(OpenAiClient::class)
        fun mockOpenAiClient(): OpenAiClient {
            return Mockito.mock(OpenAiClient::class.java)
        }

        @Singleton
        @Replaces(TelegramClient::class)
        fun mockTelegramClient(): TelegramClient {
            return Mockito.mock(TelegramClient::class.java)
        }
    }

    @Test
    fun `runDigest returns summary when messages exist`() {
        val messages = listOf(
            WhatsappMessage(
                chatJid = "chat1@s.whatsapp.net",
                chatLabel = "Family Chat",
                senderJid = "user1@s.whatsapp.net",
                fromMe = false,
                timestamp = System.currentTimeMillis() / 1000,
                messageDateUtc = "2026-05-08T10:00:00Z",
                messageType = "text",
                text = "Привет! Как дела?"
            ),
            WhatsappMessage(
                chatJid = "chat1@s.whatsapp.net",
                chatLabel = "Family Chat",
                senderJid = null,
                fromMe = true,
                timestamp = System.currentTimeMillis() / 1000 + 60,
                messageDateUtc = "2026-05-08T10:01:00Z",
                messageType = "text",
                text = "Всё хорошо, спасибо!"
            )
        )

        whenever(messageRepository.loadMessages(any())).thenReturn(messages)
        whenever(openAiClient.summarize(any())).thenReturn("🧾 Саммари: обсуждали как дела")

        val request = HttpRequest.POST("/jobs/whatsapp-summary", "")
        val response = client.toBlocking().exchange(request, Map::class.java)

        assertEquals(HttpStatus.OK, response.status)

        val body = response.body()!!
        assertEquals("ok", body["status"])
        assertEquals(2, body["messages"])

        verify(messageRepository).loadMessages(any())
        verify(openAiClient).summarize(any())

        val telegramCaptor = argumentCaptor<String>()
        verify(telegramClient).sendMessage(telegramCaptor.capture())
        assertEquals("🧾 Саммари: обсуждали как дела", telegramCaptor.firstValue)
    }

    @Test
    fun `runDigest sends no-messages notification when no messages found`() {
        whenever(messageRepository.loadMessages(any())).thenReturn(emptyList())

        val request = HttpRequest.POST("/jobs/whatsapp-summary", "")
        val response = client.toBlocking().exchange(request, Map::class.java)

        assertEquals(HttpStatus.OK, response.status)

        val body = response.body()!!
        assertEquals("no_messages", body["status"])
        assertEquals(0, body["messages"])

        verify(openAiClient, never()).summarize(any())

        val telegramCaptor = argumentCaptor<String>()
        verify(telegramClient).sendMessage(telegramCaptor.capture())
        assertTrue(telegramCaptor.firstValue.contains("новых сообщений нет"))
    }

    @Test
    fun `runDigest returns bad request when chatJids is empty`() {
        whenever(config.chatJids).thenReturn(emptyList())

        val request = HttpRequest.POST("/jobs/whatsapp-summary", "")
        val ex = assertThrows<HttpClientResponseException> {
            client.toBlocking().exchange(request, Map::class.java)
        }

        assertEquals(HttpStatus.BAD_REQUEST, ex.status)

        verify(messageRepository, never()).loadMessages(any())
        verify(openAiClient, never()).summarize(any())
        verify(telegramClient, never()).sendMessage(any())
    }

    @Test
    fun `runDigest passes prompt to OpenAI that contains message text`() {
        val messages = listOf(
            WhatsappMessage(
                chatJid = "chat1@s.whatsapp.net",
                chatLabel = "Family Chat",
                senderJid = "user1@s.whatsapp.net",
                fromMe = false,
                timestamp = System.currentTimeMillis() / 1000,
                messageDateUtc = "2026-05-08T12:00:00Z",
                messageType = "text",
                text = "Нужно купить молоко"
            )
        )

        whenever(messageRepository.loadMessages(any())).thenReturn(messages)
        whenever(openAiClient.summarize(any())).thenReturn("Саммари: купить молоко")

        val request = HttpRequest.POST("/jobs/whatsapp-summary", "")
        client.toBlocking().exchange(request, Map::class.java)

        val promptCaptor = argumentCaptor<String>()
        verify(openAiClient).summarize(promptCaptor.capture())

        val prompt = promptCaptor.firstValue
        assertTrue(prompt.contains("Нужно купить молоко"), "Prompt should contain message text")
        assertTrue(prompt.contains("Family Chat"), "Prompt should contain chat label")
        assertTrue(prompt.contains("Сформируй саммари для Telegram"), "Prompt should contain summary instruction")
    }

    @Test
    fun `runDigest response contains time range`() {
        whenever(messageRepository.loadMessages(any())).thenReturn(
            listOf(
                WhatsappMessage(
                    chatJid = "chat1@s.whatsapp.net",
                    chatLabel = "Family Chat",
                    senderJid = "user1@s.whatsapp.net",
                    fromMe = false,
                    timestamp = System.currentTimeMillis() / 1000,
                    messageDateUtc = null,
                    messageType = "text",
                    text = "Test message"
                )
            )
        )
        whenever(openAiClient.summarize(any())).thenReturn("Summary text")

        val request = HttpRequest.POST("/jobs/whatsapp-summary", "")
        val response = client.toBlocking().exchange(request, Map::class.java)

        val body = response.body()!!
        assertTrue(body.containsKey("from"), "Response should contain 'from' timestamp")
        assertTrue(body.containsKey("to"), "Response should contain 'to' timestamp")
    }
}
