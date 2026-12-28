package app.receptor.shellkit

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import receptor.shell.RegularFileOpener
import java.io.File
import java.io.FileInputStream

class NonBlockingRegularFiles(private val log: ShellLog) : RegularFileOpener {
    override fun openRegular(file: File): FileInputStream? {
        val flags = OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or OsConstants.O_NONBLOCK
        try {
            val fd = Os.open(file.path, flags, 0)
            try {
                if (!OsConstants.S_ISREG(Os.fstat(fd).st_mode)) return null
                return ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(fd))
            } finally {
                log.runOrLetRecorderHandleFailure("Regular file descriptor close failed") { Os.close(fd) }
            }
        } catch (e: ErrnoException) {
            if (e.errno != OsConstants.ENOENT) log.recordFailure("Regular file open failed")
            return null
        }
    }
}
