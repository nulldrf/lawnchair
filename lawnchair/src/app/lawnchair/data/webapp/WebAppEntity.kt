package app.lawnchair.data.webapp

import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "WebApps",
    primaryKeys = ["id", "userSerial"],
    indices = [
        Index(value = ["sourcePackage", "shortcutId", "userSerial"], unique = true),
    ],
)
data class WebAppEntity(
    val id: String,
    val sourcePackage: String,
    val shortcutId: String,
    val userSerial: Long,
    val label: String,
    val longLabel: String = "",
    val fallbackIconPng: ByteArray? = null,
    val iconColor: Int = 0,
    val installedAt: Long = System.currentTimeMillis(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WebAppEntity) return false
        return id == other.id &&
            sourcePackage == other.sourcePackage &&
            shortcutId == other.shortcutId &&
            userSerial == other.userSerial &&
            label == other.label &&
            longLabel == other.longLabel &&
            fallbackIconPng.contentEquals(other.fallbackIconPng) &&
            iconColor == other.iconColor &&
            installedAt == other.installedAt
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + sourcePackage.hashCode()
        result = 31 * result + shortcutId.hashCode()
        result = 31 * result + userSerial.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + longLabel.hashCode()
        result = 31 * result + (fallbackIconPng?.contentHashCode() ?: 0)
        result = 31 * result + iconColor
        result = 31 * result + installedAt.hashCode()
        return result
    }
}
