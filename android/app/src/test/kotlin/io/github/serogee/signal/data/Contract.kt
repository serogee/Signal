package io.github.serogee.signal.data

import com.google.firebase.firestore.Blob
import org.json.JSONTokener
import java.io.File
import java.util.Base64

/** A document as the server tests wrote it in contract/, in the types that Firestore gives. */
object Contract {
    private val folder = File(System.getProperty("contract")!!)

    fun fields(name: String) = Fields(read(name) as Map<*, *>)

    fun list(name: String): List<Fields> = (read(name) as List<*>).map { Fields(it as Map<*, *>) }

    private fun read(name: String) = withBytes(toPlain(JSONTokener(folder.resolve("$name.json").readText()).nextValue()))

    private fun withBytes(value: Any?): Any? = when {
        value is Map<*, *> && value.keys == setOf("bytes") ->
            Blob.fromBytes(Base64.getDecoder().decode(value["bytes"] as String))

        value is Map<*, *> -> value.mapValues { withBytes(it.value) }
        value is List<*> -> value.map(::withBytes)
        else -> value
    }
}
