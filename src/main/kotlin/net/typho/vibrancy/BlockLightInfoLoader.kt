package net.typho.vibrancy

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.minecraft.resources.FileToIdConverter
import net.minecraft.resources.Identifier
import net.minecraft.server.packs.resources.Resource
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.server.packs.resources.ResourceManagerReloadListener

object BlockLightInfoLoader : ResourceManagerReloadListener {
    @JvmField
    val lister = FileToIdConverter.json("rtx/block_light")
    @JvmField
    val registry = mutableMapOf<Identifier, BlockLightType>()

    init {
        registry[BlockLightType.Raytraced.id] = BlockLightType.Raytraced
        registry[BlockLightType.Conduit.id] = BlockLightType.Conduit
        registry[BlockLightType.Subtle.id] = BlockLightType.Subtle
    }

    override fun onResourceManagerReload(manager: ResourceManager) {
        registry.values.forEach { it.clear() }

        val files = mutableMapOf<Identifier, JsonObject>()
        val resources = lister.listMatchingResourceStacks(manager)

        fun JsonObject.mergeFrom(other: JsonObject): JsonObject {
            for ((key, value) in other.asMap()) {
                when (value) {
                    is JsonObject -> {
                        val current = get(key) as? JsonObject? ?: JsonObject().also { add(key, it) }
                        current.mergeFrom(value)
                    }
                    else -> add(key, value)
                }
            }

            return this
        }

        fun loadFile(id: Identifier, stack: List<Resource>): JsonObject {
            files[id]?.let { return it }

            val jsons = stack.map {
                val json = it.open().use { JsonParser.parseReader(it.reader()) as JsonObject }

                json.remove("parent")?.asString?.let { parent ->
                    val parentId = Identifier.parse(parent)
                    val parentStack = resources[lister.idToFile(parentId)] ?: throw NullPointerException("Block light parent $parentId does not exist (requested by $id)")
                    loadFile(parentId, parentStack).deepCopy().mergeFrom(json)
                } ?: json
            }

            return jsons.fold(JsonObject()) { accum, json ->
                accum.mergeFrom(json)
            }.also { files[id] = it }
        }

        for ([file, stack] in resources) {
            loadFile(lister.fileToId(file), stack)
        }

        files.forEach { [id, json] ->
            val typeId = json.remove("type")?.let { Identifier.parse(it.asString) } ?: BlockLightType.Raytraced.id
            (registry[typeId] ?: throw NullPointerException("Block light type $typeId does not exist (requested by $id)")).load(id, json)
        }
    }
}