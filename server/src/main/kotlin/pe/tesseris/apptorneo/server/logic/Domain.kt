package pe.tesseris.apptorneo.server.logic

import pe.tesseris.apptorneo.server.models.PhaseType
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.math.abs

class ApiException(val status: Int, message: String, val code: String? = null) : RuntimeException(message)

object Phones {
    fun normalize(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        val e164 = when {
            digits.startsWith("51") && digits.length == 11 -> "+$digits"
            digits.length == 9 && digits.startsWith("9") -> "+51$digits"
            digits.length == 10 && digits.startsWith("09") -> "+51${digits.drop(1)}"
            raw.trim().startsWith("+") && digits.length in 10..15 -> "+$digits"
            else -> throw ApiException(400, "Número inválido. Usa un celular peruano (9 dígitos) o formato +51.", "bad_phone")
        }
        if (!e164.matches(Regex("^\\+51[9]\\d{8}$")) && !e164.matches(Regex("^\\+\\d{10,15}$"))) {
            throw ApiException(400, "Número inválido.", "bad_phone")
        }
        return e164
    }

    fun display(e164: String): String {
        return if (e164.startsWith("+51") && e164.length == 12) {
            val n = e164.removePrefix("+51")
            "+51 ${n.take(3)} ${n.drop(3).take(3)} ${n.takeLast(3)}"
        } else e164
    }
}

object Pins {
    private val rng = SecureRandom()

    fun generate(length: Int = 4): String {
        val n = length.coerceIn(4, 6)
        val bound = 10.pow(n)
        return abs(rng.nextInt(bound)).toString().padStart(n, '0')
    }

    fun validatePlain(pin: String) {
        if (!pin.matches(Regex("^\\d{4,6}$"))) {
            throw ApiException(400, "El PIN debe tener 4 a 6 dígitos.", "bad_pin")
        }
    }

    fun salt(): String = rng.nextLong().toString(16) + rng.nextLong().toString(16)

    fun hash(pin: String, salt: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest("$salt:$pin".toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun matches(pin: String, salt: String, hash: String): Boolean = hash(pin, salt) == hash
}

private fun Int.pow(exp: Int): Int {
    var r = 1
    repeat(exp) { r *= this }
    return r
}

object Names {
    fun normalize(name: String): String =
        name.trim().lowercase()
            .replace(Regex("\\s+"), " ")
            .replace("á", "a").replace("é", "e").replace("í", "i")
            .replace("ó", "o").replace("ú", "u").replace("ü", "u").replace("ñ", "n")
}

object Phases {
    fun slotCount(type: PhaseType, filtrosTarget: Int = 16): Int = when (type) {
        PhaseType.FILTROS -> filtrosTarget
        PhaseType.LLAVE_32 -> 32
        PhaseType.OCTAVOS -> 16
        PhaseType.CUARTOS -> 8
        PhaseType.SEMIS -> 4
        PhaseType.FINAL -> 2
    }

    fun sequence(initial: PhaseType, bracketSize: Int): List<PhaseType> {
        val power = when (initial) {
            PhaseType.FILTROS -> when (bracketSize) {
                8 -> listOf(PhaseType.FILTROS, PhaseType.CUARTOS, PhaseType.SEMIS, PhaseType.FINAL)
                32 -> listOf(PhaseType.FILTROS, PhaseType.LLAVE_32, PhaseType.OCTAVOS, PhaseType.CUARTOS, PhaseType.SEMIS, PhaseType.FINAL)
                else -> listOf(PhaseType.FILTROS, PhaseType.OCTAVOS, PhaseType.CUARTOS, PhaseType.SEMIS, PhaseType.FINAL)
            }
            PhaseType.LLAVE_32 -> listOf(PhaseType.LLAVE_32, PhaseType.OCTAVOS, PhaseType.CUARTOS, PhaseType.SEMIS, PhaseType.FINAL)
            PhaseType.OCTAVOS -> listOf(PhaseType.OCTAVOS, PhaseType.CUARTOS, PhaseType.SEMIS, PhaseType.FINAL)
            PhaseType.CUARTOS -> listOf(PhaseType.CUARTOS, PhaseType.SEMIS, PhaseType.FINAL)
            PhaseType.SEMIS -> listOf(PhaseType.SEMIS, PhaseType.FINAL)
            PhaseType.FINAL -> listOf(PhaseType.FINAL)
        }
        return power
    }

    fun label(type: PhaseType): String = when (type) {
        PhaseType.FILTROS -> "Filtros"
        PhaseType.LLAVE_32 -> "Llave de 32"
        PhaseType.OCTAVOS -> "Octavos"
        PhaseType.CUARTOS -> "Cuartos"
        PhaseType.SEMIS -> "Semis"
        PhaseType.FINAL -> "Final"
    }
}

object Ids {
    fun new(prefix: String = ""): String {
        val uuid = java.util.UUID.randomUUID().toString().replace("-", "").take(12)
        return if (prefix.isEmpty()) uuid else "${prefix}_$uuid"
    }
}
