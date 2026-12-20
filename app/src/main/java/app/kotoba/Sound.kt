package app.kotoba

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

fun wavHeader(size:Int): ByteArray = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
    put("RIFF".toByteArray());putInt(size+36);put("WAVEfmt ".toByteArray());putInt(16)
    putShort(1);putShort(1);putInt(RATE);putInt(RATE*2);putShort(2);putShort(16)
    put("data".toByteArray());putInt(size)
}.array()

fun repair(file:File):Long {
    if (file.length()<44) return 0
    return RandomAccessFile(file,"rw").use {
        val ms=(it.length()-44)/BYTES_MS
        it.setLength(44+ms*BYTES_MS)
        it.seek(0);it.write(wavHeader((ms*BYTES_MS).toInt()));ms
    }
}

fun excerpt(file:File, from:Long, until:Long):ByteArray {
    require(from>=0 && until>from && until-from<=PART_MS)
    val size=((until-from)*BYTES_MS).toInt()
    val wav=ByteArray(size+44)
    wavHeader(size).copyInto(wav)
    RandomAccessFile(file,"r").use { it.seek(44+from*BYTES_MS); it.readFully(wav,44,size) }
    return wav
}

fun peak(bytes:ByteArray,count:Int):Int {
    var peak=0
    for(i in 0 until count-1 step 2) {
        val sample=(bytes[i].toInt() and 255) or (bytes[i+1].toInt() shl 8)
        peak=max(peak,abs(sample))
    }
    return peak
}

// Prefer a quiet 300 ms within the last 12 seconds of a segment.
fun partEnd(file:File,from:Long,total:Long):Long {
    val ceiling=min(total,from+PART_MS)
    if(ceiling==total) return total
    val buf=ByteArray(300*BYTES_MS)
    return RandomAccessFile(file,"r").use { f ->
        for(k in 0..39) {
            val end=ceiling-k*300
            f.seek(44+(end-300)*BYTES_MS);f.readFully(buf)
            if (peak(buf,buf.size)<450) return@use end-150
        }
        ceiling
    }
}

fun encodeM4a(wav:File,out:File,bitrate:Int=64000) {
    val encoder=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    val mux=MediaMuxer(out.path,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    try {
        val format=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC,RATE,1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE,bitrate)
        }
        encoder.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        RandomAccessFile(wav,"r").use { input ->
            input.seek(44)
            var ended=false
            var track=-1
            val info=MediaCodec.BufferInfo()
            val data=ByteArray(4096)
            var empty=0
            while(empty<2000) {
                if(!ended) {
                    val i=encoder.dequeueInputBuffer(5000)
                    if(i>=0) {
                        val b=encoder.getInputBuffer(i)!!
                        b.clear()
                        val ts=(input.filePointer-44)*1_000_000/(RATE*2)
                        val read=input.read(data,0,min(data.size,b.remaining()))
                        ended=read<0
                        if(!ended) b.put(data,0,read)
                        encoder.queueInputBuffer(i,0,max(read,0),ts,if(ended) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    }
                }
                val i=encoder.dequeueOutputBuffer(info,5000)
                if(i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track=mux.addTrack(encoder.outputFormat)
                    mux.start()
                } else if(i>=0) {
                    empty=0
                    if(info.size>0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0)
                        mux.writeSampleData(track,encoder.getOutputBuffer(i)!!,info)
                    encoder.releaseOutputBuffer(i,false)
                    if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0) break
                } else empty++
            }
            check(empty<2000 && track>=0)
        }
        mux.stop()
    } finally {
        runCatching { encoder.stop() }
        encoder.release()
        mux.release()
    }
}
