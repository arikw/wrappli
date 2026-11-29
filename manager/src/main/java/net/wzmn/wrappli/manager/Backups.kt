package net.wzmn.wrappli.manager

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import net.wzmn.wrappli.apkengine.BackupFile
import net.wzmn.wrappli.apkengine.SigningKey

/**
 * Backup and restore of the signing key and of the manager's records of all apps (name, address,
 * colors, icons, settings), as one password-protected file. What each app keeps inside itself
 * (sign-ins, cookies, site data) is not reachable from here and is not in the backup.
 */
object Backups {
    sealed interface RestoreResult {
        /** @param missing apps from the backup that are not on this phone. */
        class Restored(val count: Int, val missing: List<AppRecord>) : RestoreResult
        /** Apps on this phone are signed with a different key than the backup's. */
        class KeyConflict(val apps: List<String>) : RestoreResult
    }

    private const val PREFS = "wrappli-manager"
    private const val KEY_LAST_BACKUP = "lastBackup"

    fun create(ctx: Context, password: CharArray): ByteArray {
        val key = KeyRepository.getOrCreate(ctx)
        return BackupFile.write(BackupFile.Contents(key, AppStore.exportFiles(ctx)), password)
    }

    fun markDone(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_LAST_BACKUP, System.currentTimeMillis()).apply()

    /** 0 when there was never a backup. */
    fun lastBackup(ctx: Context): Long = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_BACKUP, 0)

    private const val KEY_HIDDEN_MISSING = "hiddenMissing"

    fun hiddenMissing(ctx: Context): Set<String> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_HIDDEN_MISSING, emptySet()).orEmpty()

    fun setMissingHidden(ctx: Context, pkg: String, hidden: Boolean) {
        val now = hiddenMissing(ctx).let { if (hidden) it + pkg else it - pkg }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY_HIDDEN_MISSING, now).apply()
    }

    /** @throws BackupFile.WrongPassword, BackupFile.NotABackup */
    fun restore(ctx: Context, bytes: ByteArray, password: CharArray): RestoreResult {
        val contents = BackupFile.read(bytes, password)
        val local = KeyRepository.existing(ctx)
        if (local != null && local.certificateSha256 != contents.key.certificateSha256) {
            // Taking the backup's key would leave the apps made with this phone's key without
            // updates. Only allowed when no such app is installed.
            val signedLocally = installedShells(ctx).filter { signedWith(ctx, it, local) }
            if (signedLocally.isNotEmpty()) return RestoreResult.KeyConflict(signedLocally.map { label(ctx, it) })
        }
        if (local == null || local.certificateSha256 != contents.key.certificateSha256) KeyRepository.replace(ctx, contents.key)
        val records = AppStore.importFiles(ctx, contents.files)
        val missing = records.filter { !isInstalled(ctx, it.packageName) }
        return RestoreResult.Restored(records.size, missing)
    }

    /** Every generated app on the phone, recorded or not (they all answer the shell action). */
    private fun installedShells(ctx: Context): List<String> =
        ctx.packageManager.queryIntentActivities(Intent(ACTION_SHELL), 0).map { it.activityInfo.packageName }.distinct()

    private fun signedWith(ctx: Context, pkg: String, key: SigningKey): Boolean {
        val sha = key.certificate.encoded.let { java.security.MessageDigest.getInstance("SHA-256").digest(it) }
        return ctx.packageManager.hasSigningCertificate(pkg, sha, PackageManager.CERT_INPUT_SHA256)
    }

    private fun label(ctx: Context, pkg: String): String = try {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        pkg
    }

    private fun isInstalled(ctx: Context, pkg: String) = try {
        ctx.packageManager.getPackageInfo(pkg, 0); true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private const val ACTION_SHELL = "net.wzmn.wrappli.action.SHELL"
}
