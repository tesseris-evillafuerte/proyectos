package pe.tesseris.apptorneo.server.store

import pe.tesseris.apptorneo.server.logic.ApiException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64

class PhotoStore(private val dir: Path) {
    fun save(id: String, photoBase64: String?): String? {
        val raw = photoBase64?.trim()?.ifBlank { null } ?: return null
        val payload = raw.substringAfter("base64,", raw)
        val bytes = try {
            Base64.getDecoder().decode(payload)
        } catch (_: IllegalArgumentException) {
            throw ApiException(400, "La foto no se pudo leer. Prueba otra imagen.", "bad_photo")
        }
        if (bytes.size > 1_500_000) {
            throw ApiException(400, "La foto pesa demasiado (máx. 1.5 MB).", "photo_big")
        }
        if (bytes.size < 32) {
            throw ApiException(400, "La foto está vacía o rota.", "bad_photo")
        }
        Files.createDirectories(dir)
        Files.write(dir.resolve("$id.jpg"), bytes)
        return "/api/photos/$id"
    }

    fun load(id: String): ByteArray? {
        val path = dir.resolve("$id.jpg")
        if (!Files.exists(path)) return null
        return Files.readAllBytes(path)
    }

    fun delete(id: String) {
        Files.deleteIfExists(dir.resolve("$id.jpg"))
    }
}
