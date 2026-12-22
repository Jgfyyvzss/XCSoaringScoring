package io.github.jgfyyvzss.xcsoaringscoring.storage

import android.content.Context
import androidx.documentfile.provider.DocumentFile

/**
 * Writes `.cup`/`.xctsk` exports into an arbitrary, pilot-chosen SAF folder - see
 * docs/FEATURE-cup-xctsk-export.md. Deliberately separate from `XcsoarFolderStore`:
 * this isn't XCSoar-folder business, there's no `tasks`/`waypoints` subfolder
 * resolution, just a flat write into whatever folder was granted.
 */
object ExportFolderStore {

    /**
     * Overwrites [filename] in [folder] if it already exists, otherwise creates it.
     * Uses `listFiles()` + a manual name match rather than `DocumentFile.findFile()` -
     * the latter can silently miss existing documents on some devices/providers (see
     * CLAUDE.md gotcha 4 and the identical fix in `XcsoarFolderStore.resolveTargetFile()`),
     * which would otherwise surface here as a provider auto-renaming the file on a
     * collision it was never told about.
     */
    fun writeFile(context: Context, folder: DocumentFile, filename: String, bytes: ByteArray): Boolean {
        val existing = folder.listFiles().firstOrNull { it.isFile && it.name.equals(filename, ignoreCase = true) }
        val target = existing ?: folder.createFile("application/octet-stream", filename)
        target ?: return false
        return try {
            context.contentResolver.openOutputStream(target.uri, "wt")?.use { out ->
                out.write(bytes)
            }
            true
        } catch (e: Exception) {
            false
        }
    }
}
