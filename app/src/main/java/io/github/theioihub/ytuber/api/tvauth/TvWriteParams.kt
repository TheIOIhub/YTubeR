package io.github.theioihub.ytuber.api.tvauth

import java.net.URLEncoder
import java.util.Base64

// Minimal protobuf writer for the innertube write params: varints,
// length-delimited strings and nested messages, written in field order.
// Layouts verified against OpenTubeX's hand-rolled encoders and YouTube.js
// protos (misc/params.proto); layouts recorded in the 0.3.1 spike notes.

private sealed interface ProtoValue {
    data class Varint(val value: Int) : ProtoValue
    data class Text(val value: String) : ProtoValue
    data class Message(val fields: List<Pair<Int, ProtoValue>>) : ProtoValue
}

private fun writeVarint(out: MutableList<Byte>, value: Int) {
    var remaining = value
    while (remaining > 0x7f) {
        out.add(((remaining and 0x7f) or 0x80).toByte())
        remaining = remaining ushr 7
    }
    out.add(remaining.toByte())
}

private fun encodeFields(fields: List<Pair<Int, ProtoValue>>): ByteArray {
    val out = mutableListOf<Byte>()
    for ((field, value) in fields) {
        when (value) {
            is ProtoValue.Varint -> {
                writeVarint(out, field shl 3)
                writeVarint(out, value.value)
            }
            is ProtoValue.Text -> {
                val bytes = value.value.toByteArray(Charsets.UTF_8)
                writeVarint(out, (field shl 3) or 2)
                writeVarint(out, bytes.size)
                bytes.forEach { out.add(it) }
            }
            is ProtoValue.Message -> {
                val bytes = encodeFields(value.fields)
                writeVarint(out, (field shl 3) or 2)
                writeVarint(out, bytes.size)
                bytes.forEach { out.add(it) }
            }
        }
    }
    return out.toByteArray()
}

/** Standard base64, URL-encoded — the form YouTube's clients send params in. */
private fun encodeParams(fields: List<Pair<Int, ProtoValue>>): String {
    val b64 = Base64.getEncoder().encodeToString(encodeFields(fields))
    return URLEncoder.encode(b64, "UTF-8")
}

/** Params for `comment/create_comment`: `{2: videoId, 5: {}, 10: 7}`. */
fun createCommentParams(videoId: String): String = encodeParams(
    listOf(
        2 to ProtoValue.Text(videoId),
        5 to ProtoValue.Message(emptyList()),
        10 to ProtoValue.Varint(7)
    )
)

/** Params for `comment/create_comment_reply`: adds the parent comment id. */
fun createReplyParams(videoId: String, parentCommentId: String): String = encodeParams(
    listOf(
        2 to ProtoValue.Text(videoId),
        4 to ProtoValue.Text(parentCommentId),
        5 to ProtoValue.Message(listOf(1 to ProtoValue.Varint(0))),
        10 to ProtoValue.Varint(7)
    )
)

private fun liveMessageFields(videoId: String, channelId: String): List<Pair<Int, ProtoValue>> =
    listOf(
        1 to ProtoValue.Message(
            listOf(
                5 to ProtoValue.Message(
                    listOf(
                        1 to ProtoValue.Text(channelId),
                        2 to ProtoValue.Text(videoId)
                    )
                )
            )
        ),
        2 to ProtoValue.Varint(1),
        3 to ProtoValue.Varint(4)
    )

/** Params for `live_chat/send_message`: `{1:{5:{1:channelId, 2:videoId}}, 2:1, 3:4}`. */
fun liveMessageParams(videoId: String, channelId: String): String =
    encodeParams(liveMessageFields(videoId, channelId))

/**
 * Plain standard base64 of the live-message params, without URL-encoding.
 * The send_message endpoint base64-decodes `params` (TYPE_BYTES) and rejects
 * the URL-encoded form — live-verified in the comments-livechat-write spike.
 */
fun liveMessageParamsRaw(videoId: String, channelId: String): String =
    Base64.getEncoder().encodeToString(encodeFields(liveMessageFields(videoId, channelId)))

/** YouTube.js shape: base64 of the URL-encoded base64 (fallback variant). */
fun liveMessageParamsDoubleEncoded(videoId: String, channelId: String): String {
    val urlEncoded = URLEncoder.encode(liveMessageParamsRaw(videoId, channelId), "UTF-8")
    return Base64.getEncoder().encodeToString(urlEncoded.toByteArray(Charsets.UTF_8))
}
