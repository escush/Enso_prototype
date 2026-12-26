package com.timmnery.enso

import android.util.AtomicFile
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 파일 하나에 값을 안전하게 보관해요. 쓰다가 꺼져도 이전 내용이 남고, 하루에 한 번 사본을 남겨서
 * 파일이 망가지면 가장 최근 사본으로 돌아가요.
 */
class Saved<T>(private val dir: File, private val name: String, private val encode: (T) -> String, private val decode: (String) -> T) {
    private val file = AtomicFile(File(dir, "$name.json"))
    private val backups = File(dir, "backup").apply { mkdirs() }
    private val lock = Mutex()

    fun load(): T? {
        if (file.baseFile.exists()) {
            runCatching { return decode(file.readFully().decodeToString()) }
            file.baseFile.copyTo(File(dir, "$name.broken-${System.currentTimeMillis()}.json"), overwrite = true)
        }
        return copies().firstNotNullOfOrNull { f -> runCatching { decode(f.readText()) }.getOrNull() }
    }

    fun copies(): List<File> = backups.listFiles { f -> f.name.startsWith("$name-") }.orEmpty().sortedByDescending { it.name }

    suspend fun save(value: T) = lock.withLock {
        val text = encode(value)
        val today = File(backups, "$name-${LocalDate.now()}.json")
        // 오늘 처음 저장할 때, 덮어쓰기 전의 내용을 사본으로 남겨요.
        if (!today.exists() && file.baseFile.exists()) file.baseFile.copyTo(today)
        val out = file.startWrite()
        try { out.write(text.encodeToByteArray()); file.finishWrite(out) } catch (e: Exception) { file.failWrite(out); throw e }
        copies().drop(KEEP).forEach { it.delete() }
    }

    @OptIn(FlowPreview::class)
    fun follow(scope: CoroutineScope, values: StateFlow<T>) {
        scope.launch(Dispatchers.IO) { values.drop(1).debounce(400).collect { v -> runCatching { save(v) } } }
    }

    private companion object { const val KEEP = 14 }
}
