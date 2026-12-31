package android.print

import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.IOException

/**
 * Writes what an adapter would print into a file, without the system's print screen. In this package because
 * Android hides the constructors of the two callbacks from the others; it lets apps use them ("unsupported" in
 * its lists up to Android 16). Should that end, [write] gives the error and the caller opens the print screen.
 */
object PdfFile {
    fun write(adapter: PrintDocumentAdapter, attributes: PrintAttributes, file: File, done: (Throwable?) -> Unit) {
        var target: ParcelFileDescriptor? = null
        var ended = false
        fun end(error: Throwable?) {
            if (ended) return
            ended = true
            runCatching { target?.close() }
            runCatching { adapter.onFinish() }
            done(error)
        }
        try {
            adapter.onStart()
            adapter.onLayout(null, attributes, CancellationSignal(), object : PrintDocumentAdapter.LayoutResultCallback() {
                override fun onLayoutFinished(info: PrintDocumentInfo?, changed: Boolean) {
                    try {
                        val mode = ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_READ_WRITE
                        val opened = ParcelFileDescriptor.open(file, mode)
                        target = opened
                        adapter.onWrite(arrayOf(PageRange.ALL_PAGES), opened, CancellationSignal(), object : PrintDocumentAdapter.WriteResultCallback() {
                            override fun onWriteFinished(pages: Array<out PageRange>?) = end(if (file.length() > 0) null else IOException("empty PDF"))
                            override fun onWriteFailed(error: CharSequence?) = end(IOException("PDF not written: $error"))
                            override fun onWriteCancelled() = end(IOException("PDF cancelled"))
                        })
                    } catch (e: Throwable) {
                        end(e)
                    }
                }

                override fun onLayoutFailed(error: CharSequence?) = end(IOException("PDF not laid out: $error"))
                override fun onLayoutCancelled() = end(IOException("PDF cancelled"))
            }, null)
        } catch (e: Throwable) { // also IllegalAccessError
            end(e)
        }
    }
}
