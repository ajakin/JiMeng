package com.jimeng.notes

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 全量备份 / 恢复：把全部便签（含图片）打包成 zip 存到 下载/jimeng/。
 * 卸载重装、换机、误删后可从备份一键恢复，防止更新丢数据。
 */
object BackupManager {
    private const val PREFS = "jimeng_settings"
    private const val K_LAST_BACKUP = "last_backup"
    private const val K_LAST_AUTO = "last_auto_backup_day"

    fun lastBackupTime(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(K_LAST_BACKUP, 0)

    /** 手动备份：打包全部便签 → 下载/jimeng/jimeng_backup_<时间>.zip，返回文件名 */
    fun backupAll(context: Context): Result<String> = runCatching {
        val bytes = packNotes(context)
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val name = "jimeng_backup_$ts.zip"
        ExportManager.saveToDownloads(context, name, "application/zip", bytes)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(K_LAST_BACKUP, System.currentTimeMillis()).apply()
        name
    }

    /** 每日自动备份（固定名覆盖写），当天已备过则跳过；返回是否执行 */
    fun autoBackupIfNeeded(context: Context): Boolean {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
        if (sp.getString(K_LAST_AUTO, "") == today) return false
        return runCatching {
            val bytes = packNotes(context)
            ExportManager.saveToDownloads(context, "jimeng_backup_auto.zip", "application/zip", bytes)
            sp.edit().putString(K_LAST_AUTO, today)
                .putLong(K_LAST_BACKUP, System.currentTimeMillis()).apply()
        }.isSuccess
    }

    /** 打包 notes 目录：每个便签的 note.json 与图片目录（跳过损坏目录） */
    private fun packNotes(context: Context): ByteArray {
        val notesDir = File(context.filesDir, "notes")
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            val dirs = notesDir.listFiles { f -> f.isDirectory } ?: emptyArray()
            for (d in dirs) {
                val nf = File(d, "note.json")
                if (!nf.exists()) continue
                zip.putNextEntry(ZipEntry("notes/${d.name}/note.json"))
                zip.write(nf.readBytes())
                zip.closeEntry()
                File(d, "images").listFiles()?.forEach { img ->
                    if (img.isFile) {
                        zip.putNextEntry(ZipEntry("notes/${d.name}/images/${img.name}"))
                        zip.write(img.readBytes())
                        zip.closeEntry()
                    }
                }
            }
        }
        return baos.toByteArray()
    }

    /**
     * 从备份 zip 恢复。先解到临时目录校验（note.json 可解析）再落位；
     * 同 id 覆盖更新。返回 (新增条数, 更新条数)。
     */
    fun restoreFrom(context: Context, uri: Uri): Result<Pair<Int, Int>> = runCatching {
        val tmpRoot = File(context.cacheDir, "restore_tmp").apply { deleteRecursively(); mkdirs() }
        try {
            // 解压到临时目录（过滤非法路径）
            val entryRe = Regex("^notes/([^/]+)/(note\\.json|images/([^/]+))$")
            context.contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val m = entryRe.matchEntire(entry.name)
                        if (m != null && !entry.isDirectory && !m.groupValues[1].contains("..")) {
                            val id = m.groupValues[1]
                            val target = if (m.groupValues[2] == "note.json") {
                                File(tmpRoot, "$id/note.json")
                            } else {
                                File(tmpRoot, "$id/images/${m.groupValues[3]}")
                            }
                            target.parentFile?.mkdirs()
                            target.outputStream().use { zip.copyTo(it) }
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            } ?: throw IllegalStateException("无法读取备份文件")

            // 校验并落位
            val notesDir = File(context.filesDir, "notes")
            var added = 0
            var updated = 0
            for (d in tmpRoot.listFiles() ?: emptyArray()) {
                val nf = File(d, "note.json")
                if (!nf.exists()) continue
                val text = nf.readText(Charsets.UTF_8)
                if (NoteRepository.parseNote(text) == null) continue   // 损坏的条目跳过
                val dest = File(notesDir, d.name)
                val existed = dest.exists()
                dest.deleteRecursively()
                d.copyRecursively(dest, overwrite = true)
                if (existed) updated++ else added++
            }
            if (added + updated == 0) throw IllegalStateException("备份文件里没有有效便签")
            added to updated
        } finally {
            tmpRoot.deleteRecursively()
        }
    }
}
