package com.timmnery.enso

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import com.timmnery.enso.core.sounds
import java.io.File
import java.nio.ByteBuffer

/** 화면과 소리를 다시 만들지 않고 한 파일에 옮겨 담아요. 화질은 그대로고 금방 끝나요. */
object Mux {
    private class Reel(file: File) {
        val from = MediaExtractor().apply { setDataSource(file.path) }
        /** 이 파일의 화면과 소리가 새 파일에서 받은 번호. */
        val seats = mutableMapOf<Int, Int>()
        val time get() = from.sampleTime
        /** 남은 조각이 있는지. 소리는 첫 조각의 시간이 0보다 조금 이를 때가 있어서 시간으로 보면 안 돼요. */
        val more get() = seats.isNotEmpty() && from.sampleTrackIndex >= 0
    }

    fun join(files: List<File>, out: File, webm: Boolean, step: () -> Unit) {
        val reels = files.map(::Reel); val mux = MediaMuxer(out.path, if (webm) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); var begun = false
        try {
            var most = 1 shl 20; val kinds = mutableSetOf<String>(); val aac = mutableSetOf<Int>()
            for (r in reels) for (i in 0 until r.from.trackCount) {
                val f = r.from.getTrackFormat(i); val kind = f.getString(MediaFormat.KEY_MIME).orEmpty().substringBefore('/')
                // 화면 하나, 소리 하나만 담아요. 자막 같은 것은 건너뛰어요.
                if (kind != "video" && kind != "audio" || !kinds.add(kind)) continue
                if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) most = maxOf(most, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                val plain = f.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC; if (plain && f.containsKey(MediaFormat.KEY_IS_ADTS)) f.setInteger(MediaFormat.KEY_IS_ADTS, 0)
                val seat = mux.addTrack(f); if (plain) aac += seat; r.seats[i] = seat; r.from.selectTrack(i)
            }
            check("video" in kinds || "audio" in kinds) { "no tracks" }
            mux.start(); begun = true
            val zero = reels.filter { it.more }.minOf { it.time }; val filled = mutableSetOf<Int>()
            var box = ByteBuffer.allocateDirect(most); val info = MediaCodec.BufferInfo(); var n = 0
            while (true) {
                // 화면과 소리가 가까이 놓이게, 시간이 이른 것부터 담아요.
                val r = reels.filter { it.more }.minByOrNull { it.time } ?: break
                if (Build.VERSION.SDK_INT >= 28 && r.from.sampleSize > box.capacity()) box = ByteBuffer.allocateDirect(r.from.sampleSize.toInt() + (1 shl 16))
                box.clear(); val size = r.from.readSampleData(box, 0); if (size < 0) { if (!r.from.advance()) r.seats.clear(); continue }
                val seat = r.seats[r.from.sampleTrackIndex]
                if (seat != null) {
                    filled += seat; val at = r.time - zero
                    val parts = if (seat in aac) sounds(size) { box.get(it).toInt() } else emptyList()
                    if (parts.isEmpty()) { info.set(0, size, at, if (r.from.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0); mux.writeSampleData(seat, box, info) }
                    else parts.forEachIndexed { i, s -> info.set(s.at, s.size, at + i * 1_024_000_000L / s.hz, MediaCodec.BUFFER_FLAG_KEY_FRAME); mux.writeSampleData(seat, box, info) }
                }
                if (!r.from.advance()) r.seats.clear(); if (++n % 200 == 0) step()
            }
            check(filled.size == kinds.size) { "empty track" }
        } finally { reels.forEach { it.from.release() }; try { if (begun) mux.stop() } finally { mux.release() } }
    }
}
