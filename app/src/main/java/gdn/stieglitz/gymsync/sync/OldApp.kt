package gdn.stieglitz.gymsync.sync

import android.content.Context
import android.content.pm.PackageManager

/** Also listed under <queries> in the manifest, otherwise Android would hide it. */
const val OLD_PACKAGE = "gdn.stieglitz.lanistasync"

/**
 * Until 0.1 the app was called Lanista Sync and had another package name. While it is installed,
 * both would write the same trainings to Health Connect, and neither can touch the records of the
 * other. So [SyncWorker] does not run then, and the screens say why.
 */
fun oldAppInstalled(context: Context): Boolean = try {
    context.packageManager.getPackageInfo(OLD_PACKAGE, 0)
    true
} catch (_: PackageManager.NameNotFoundException) {
    false
}
