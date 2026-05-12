package com.musup.summary

import com.google.cloud.firestore.Firestore
import com.google.cloud.firestore.FirestoreOptions
import com.google.cloud.firestore.Query
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory

@Singleton
open class WhatsappMessageRepository(private val config: SummaryConfig) {

    private val log = LoggerFactory.getLogger(WhatsappMessageRepository::class.java)

    private val db: Firestore = FirestoreOptions.newBuilder()
        .setProjectId(config.gcpProjectId)
        .setDatabaseId(config.firestoreDatabaseId)
        .build()
        .service

    fun loadMessages(fromTs: Long): List<WhatsappMessage> {
        val result = mutableListOf<WhatsappMessage>()

        for (chatJid in config.chatJids) {
            log.debug("Querying Firestore for chatJid={} from timestamp={}", chatJid, fromTs)
            val snapshot = db.collection(config.collectionName)
                .whereEqualTo("chatJid", chatJid)
                .whereGreaterThanOrEqualTo("timestamp", fromTs)
                .orderBy("timestamp", Query.Direction.ASCENDING)
                .get()
                .get()

            for (doc in snapshot.documents) {
                val data = doc.data
                if (data.isNullOrEmpty()) continue

                val text = data["text"]?.toString()?.trim().orEmpty()
                if (text.isBlank()) continue

                result += WhatsappMessage(
                    chatJid = data["chatJid"]?.toString().orEmpty(),
                    chatLabel = config.chatLabels[data["chatJid"]?.toString()]
                        ?: data["chatJid"]?.toString().orEmpty(),
                    senderJid = data["senderJid"]?.toString(),
                    fromMe = data["fromMe"] as? Boolean ?: false,
                    timestamp = (data["timestamp"] as? Number)?.toLong() ?: 0L,
                    messageDateUtc = data["messageDateUtc"]?.toString(),
                    messageType = data["messageType"]?.toString().orEmpty(),
                    text = text
                )
            }
        }

        log.info("Loaded {} messages from Firestore", result.size)
        return result.sortedBy { it.timestamp }
    }
}
