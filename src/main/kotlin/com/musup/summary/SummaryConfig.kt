package com.musup.summary

import io.micronaut.context.annotation.ConfigurationProperties

@ConfigurationProperties("musup")
open class SummaryConfig {

    lateinit var gcpProjectId: String
    lateinit var firestoreDatabaseId: String
    lateinit var collectionName: String

    var digestWindowHours: Long = 24

    lateinit var openaiApiKey: String
    lateinit var openaiModel: String

    lateinit var telegramBotToken: String
    lateinit var telegramChatId: String

    var chatJids: List<String> = emptyList()

    var chatLabelsCsv: String = ""
        set(value) {
            field = value
            chatLabels = value.split(",")
                .filter { it.contains("=") }
                .associate {
                    val (k, v) = it.split("=", limit = 2)
                    k.trim() to v.trim()
                }
        }

    var chatLabels: Map<String, String> = emptyMap()
        private set
}
