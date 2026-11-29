package net.wzmn.wrappli.manager

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor

/**
 * Android's own backup (Seedvault, Google's or others) and phone-to-phone transfer, as automatic full
 * backup following `data_extraction_rules.xml`, with one addition: the signing key. Its file on the
 * phone is encrypted under a Keystore key that stays on this phone, so for the moment of the
 * backup a plain copy is written ([KeyRepository.BACKUP_FILE], taken only into end-to-end encrypted
 * backups) and removed right after. After a restore [KeyRepository] encrypts it again under this
 * phone's own Keystore key.
 */
class ManagerBackupAgent : BackupAgent() {
    override fun onFullBackup(data: FullBackupDataOutput) {
        try {
            runCatching { KeyRepository.writeBackupCopy(this) }
            super.onFullBackup(data)
        } finally {
            KeyRepository.deleteBackupCopy(this)
        }
    }

    override fun onRestoreFinished() {
        super.onRestoreFinished()
        runCatching { KeyRepository.existing(this) }
    }

    // Key-value backup is not used (fullBackupOnly).
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) = Unit
    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit
}
