package app.lawnchair.data.webapp

import android.content.Context
import android.os.UserHandle
import app.lawnchair.icons.iconpack.CustomImageIconHelper
import com.android.launcher3.LauncherSettings
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.model.data.WorkspaceItemInfo
import com.android.launcher3.shortcuts.ShortcutKey

class WebAppInfo : AppInfo {
    val webAppId: String
    val sourcePackage: String
    val shortcutId: String
    val defaultLabel: String
    val fallbackIconPng: ByteArray?
    val fallbackIconColor: Int

    constructor(entity: WebAppEntity, user: UserHandle) : super() {
        this.webAppId = entity.id
        this.sourcePackage = entity.sourcePackage
        this.shortcutId = entity.shortcutId
        this.defaultLabel = entity.label
        this.fallbackIconPng = entity.fallbackIconPng
        this.fallbackIconColor = entity.iconColor
        this.itemType = LauncherSettings.Favorites.ITEM_TYPE_APPLICATION
        this.container = LauncherSettings.Favorites.CONTAINER_ALL_APPS
        this.user = user
        this.componentName = CustomImageIconHelper.webAppOverrideKey(entity.id, user).componentName
        this.intent = ShortcutKey.makeIntent(entity.shortcutId, entity.sourcePackage)
        this.title = entity.label
        this.contentDescription = entity.label
    }

    constructor(other: WebAppInfo) : super(other) {
        this.webAppId = other.webAppId
        this.sourcePackage = other.sourcePackage
        this.shortcutId = other.shortcutId
        this.defaultLabel = other.defaultLabel
        this.fallbackIconPng = other.fallbackIconPng
        this.fallbackIconColor = other.fallbackIconColor
    }

    override fun clone(): AppInfo = WebAppInfo(this)

    // Never return sourcePackage here: keep PWA identity isolated from its host browser.
    override fun getTargetPackage(): String = CustomImageIconHelper.WEBAPP_OVERRIDE_PACKAGE

    override fun makeWorkspaceItem(context: Context): WorkspaceItemInfo {
        val liveShortcut = WebAppRepository.INSTANCE.get(context)
            .queryShortcutInfo(sourcePackage, shortcutId, user)
        val wsInfo = if (liveShortcut != null) {
            WorkspaceItemInfo(liveShortcut, context)
        } else {
            WorkspaceItemInfo().apply {
                itemType = LauncherSettings.Favorites.ITEM_TYPE_DEEP_SHORTCUT
                user = this@WebAppInfo.user
                intent = ShortcutKey.makeIntent(shortcutId, sourcePackage)
            }
        }
        wsInfo.bitmap = bitmap.clone()
        wsInfo.title = title
        wsInfo.contentDescription = contentDescription
        wsInfo.runtimeStatusFlags = runtimeStatusFlags
        return wsInfo
    }
}
