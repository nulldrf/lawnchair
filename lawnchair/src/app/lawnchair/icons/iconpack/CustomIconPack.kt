package app.lawnchair.icons.iconpack

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.content.res.XmlResourceParser
import android.graphics.drawable.Drawable
import android.util.Xml
import app.lawnchair.icons.ClockMetadata
import app.lawnchair.icons.ExtendedBitmapDrawable
import app.lawnchair.icons.picker.IconEntry
import app.lawnchair.icons.picker.IconPickerCategory
import app.lawnchair.icons.picker.IconPickerItem
import app.lawnchair.icons.picker.IconType
import com.android.launcher3.R
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory

class CustomIconPack(context: Context, packPackageName: String) : IconPack(context, packPackageName) {

    private val packResources = context.packageManager.getResourcesForApplication(packPackageName)
    private val componentMap = mutableMapOf<ComponentName, IconEntry>()
    private val calendarMap = mutableMapOf<ComponentName, IconEntry>()
    private val clockMap = mutableMapOf<ComponentName, IconEntry>()
    private val clockMetas = mutableMapOf<IconEntry, ClockMetadata>()

    private val idCache = mutableMapOf<String, Int>()

    override val label = context.packageManager.let { pm ->
        pm.getApplicationInfo(packPackageName, 0).loadLabel(pm).toString()
    }

    init {
        startLoad()
    }

    override fun getIcon(componentName: ComponentName) = componentMap[componentName]
    override fun getCalendar(componentName: ComponentName) = calendarMap[componentName]
    override fun getClock(entry: IconEntry) = clockMetas[entry]

    override fun getCalendars(): MutableSet<ComponentName> = calendarMap.keys
    override fun getClocks(): MutableSet<ComponentName> = clockMap.keys

    override fun getIcon(iconEntry: IconEntry, iconDpi: Int): Drawable? {
        val id = getDrawableId(iconEntry.name)
        if (id == 0) return null
        return try {
            ExtendedBitmapDrawable.wrap(
                packResources,
                packResources.getDrawableForDensity(id, iconDpi, null),
                true,
            )
        } catch (_: Resources.NotFoundException) {
            null
        }
    }

    fun createFromExternalPicker(icon: Intent.ShortcutIconResource): IconPickerItem? {
        @SuppressLint("DiscouragedApi")
        val id = packResources.getIdentifier(icon.resourceName, null, null)
        if (id == 0) return null
        val simpleName = packResources.getResourceEntryName(id)
        return IconPickerItem(packPackageName, simpleName, simpleName, IconType.Normal)
    }

    override fun loadInternal() {
        val compStart = "ComponentInfo{"
        val compStartLength = compStart.length
        val compEnd = "}"
        val compEndLength = compEnd.length
        val xml = openXml("appfilter") ?: return
        try {
            val parseXml = xml.parser
            while (parseXml.next() != XmlPullParser.END_DOCUMENT) {
                if (parseXml.eventType != XmlPullParser.START_TAG) continue
                val name = parseXml.name
                val isCalendar = name == "calendar"
                when (name) {
                    "item", "calendar" -> {
                        var componentName: String? = parseXml["component"]
                        val drawableName = parseXml[if (isCalendar) "prefix" else "drawable"]
                        if (componentName != null && drawableName != null) {
                            if (componentName.startsWith(compStart) && componentName.endsWith(compEnd)) {
                                componentName = componentName.substring(compStartLength, componentName.length - compEndLength)
                            }
                            val parsed = ComponentName.unflattenFromString(componentName)
                            if (parsed != null) {
                                if (isCalendar) {
                                    calendarMap[parsed] = IconEntry(packPackageName, drawableName, IconType.Calendar)
                                } else {
                                    componentMap[parsed] = IconEntry(packPackageName, drawableName, IconType.Normal)
                                }
                            }
                        }
                    }

                    "dynamic-clock" -> {
                        val drawableName = parseXml["drawable"]
                        if (drawableName != null) {
                            if (parseXml is XmlResourceParser) {
                                clockMetas[IconEntry(packPackageName, drawableName, IconType.Normal)] = ClockMetadata(
                                    parseXml.getAttributeIntValue(null, "hourLayerIndex", -1),
                                    parseXml.getAttributeIntValue(null, "minuteLayerIndex", -1),
                                    parseXml.getAttributeIntValue(null, "secondLayerIndex", -1),
                                    parseXml.getAttributeIntValue(null, "defaultHour", 0),
                                    parseXml.getAttributeIntValue(null, "defaultMinute", 0),
                                    parseXml.getAttributeIntValue(null, "defaultSecond", 0),
                                )
                            }
                        }
                    }
                }
            }
            componentMap.forEach { (componentName, iconEntry) ->
                if (clockMetas.containsKey(iconEntry)) {
                    clockMap[componentName] = iconEntry
                }
            }
        } catch (e: PackageManager.NameNotFoundException) {
            e.printStackTrace()
        } catch (e: XmlPullParserException) {
            e.printStackTrace()
        } catch (e: IOException) {
            e.printStackTrace()
        } catch (e: IllegalStateException) {
            e.printStackTrace()
        } finally {
            xml.close()
        }
    }

    override fun getAllIcons(): Flow<List<IconPickerCategory>> = flow {
        load()

        val result = mutableListOf<IconPickerCategory>()

        var currentTitle: String? = null
        val currentItems = mutableListOf<IconPickerItem>()

        suspend fun endCategory() {
            if (currentItems.isEmpty()) return
            val title = currentTitle ?: context.getString(R.string.icon_picker_default_category)
            result.add(IconPickerCategory(title, ArrayList(currentItems)))
            currentTitle = null
            currentItems.clear()
            emit(ArrayList(result))
        }

        val xml = openXml("drawable")
        try {
            val parser = xml?.parser
            while (parser != null && parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                when (parser.name) {
                    "category" -> {
                        val title = parser["title"] ?: continue
                        endCategory()
                        currentTitle = title
                    }

                    "item" -> {
                        val drawableName = parser["drawable"] ?: continue
                        val resId = getDrawableId(drawableName)
                        if (resId != 0) {
                            val item = IconPickerItem(packPackageName, drawableName, drawableName, IconType.Normal)
                            currentItems.add(item)
                        }
                    }
                }
            }
        } finally {
            xml?.close()
        }
        endCategory()
    }.flowOn(Dispatchers.IO)

    /**
     * Scans the pack's `drawable.xml` (and `appfilter.xml` fallback) for up to [limit] icons whose
     * drawable name contains [query] (case-insensitive). Filters by name before resolving resource
     * IDs and stops early at [limit] so quick-pick lookups stay fast even on large icon packs.
     */
    fun findMatchingIcons(query: String, limit: Int): List<IconPickerItem> {
        if (query.isBlank() || limit <= 0) return emptyList()
        val results = ArrayList<IconPickerItem>(limit)
        val seen = HashSet<String>(limit)

        val xml = openXml("drawable")
        try {
            val parser = xml?.parser
            while (parser != null && results.size < limit && parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG || parser.name != "item") continue
                val drawableName = parser["drawable"] ?: continue
                if (!drawableName.contains(query, ignoreCase = true)) continue
                if (!seen.add(drawableName)) continue
                if (getDrawableId(drawableName) != 0) {
                    results.add(IconPickerItem(packPackageName, drawableName, drawableName, IconType.Normal))
                }
            }
        } catch (_: Throwable) {
            // Fall through to appfilter fallback below
        } finally {
            xml?.close()
        }

        if (results.size < limit) {
            loadBlocking()
            for (entry in componentMap.values) {
                if (results.size >= limit) break
                val drawableName = entry.name
                if (!drawableName.contains(query, ignoreCase = true)) continue
                if (!seen.add(drawableName)) continue
                if (getDrawableId(drawableName) != 0) {
                    results.add(IconPickerItem(packPackageName, drawableName, drawableName, entry.type))
                }
            }
        }
        return results
    }

    @SuppressLint("DiscouragedApi")
    private fun getDrawableId(name: String) = idCache.getOrPut(name) {
        packResources.getIdentifier(name, "drawable", packPackageName)
    }

    private class CloseableXmlParser(
        val parser: XmlPullParser,
        private val stream: java.io.Closeable? = null,
    ) : java.io.Closeable {
        override fun close() {
            runCatching {
                if (parser is XmlResourceParser) {
                    parser.close()
                }
            }
            runCatching { stream?.close() }
        }
    }

    /**
     * Opens a closeable [XmlPullParser] for the named XML resource inside the icon pack.
     *
     * Previously this method redundantly called [PackageManager.getResourcesForApplication]
     * on every invocation, creating a new [Resources] object (and therefore a new APK mmap
     * entry) each time — even though [packResources] was already available as a field.
     * It now uses [packResources] directly, so no additional APK mapping is created.
     */
    private fun openXml(name: String): CloseableXmlParser? {
        try {
            @SuppressLint("DiscouragedApi")
            val resourceId = packResources.getIdentifier(name, "xml", packPackageName)
            return if (resourceId != 0) {
                val parser = context.packageManager.getXml(packPackageName, resourceId, null) ?: return null
                CloseableXmlParser(parser)
            } else {
                val inputStream = packResources.assets.open("$name.xml")
                try {
                    val factory = XmlPullParserFactory.newInstance()
                    val parser = factory.newPullParser()
                    parser.setInput(inputStream, Xml.Encoding.UTF_8.toString())
                    CloseableXmlParser(parser, inputStream)
                } catch (t: Throwable) {
                    runCatching { inputStream.close() }
                    throw t
                }
            }
        } catch (_: PackageManager.NameNotFoundException) {
        } catch (_: IOException) {
        } catch (_: XmlPullParserException) {
        }
        return null
    }
}

private operator fun XmlPullParser.get(key: String): String? = this.getAttributeValue(null, key)
