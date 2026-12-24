package com.lumawing.sdk.topon

import org.junit.Assert.*
import org.junit.Test
import org.objectweb.asm.ClassReader
import org.objectweb.asm.Type
import org.objectweb.asm.tree.*
import java.net.JarURLConnection

/** Check the actual adapter bytecode against the SDK versions Gradle resolved. */
class TopOnAdapterLinkageTest {
    private val classes = mutableMapOf<String, ClassNode?>()
    private fun read(name: String): ClassNode? = classes.getOrPut(name) {
        javaClass.classLoader!!.getResourceAsStream("$name.class")?.use { input ->
            ClassNode().also { ClassReader(input).accept(it, 0) }
        }
    }

    private fun hasMember(owner: String, name: String, descriptor: String, method: Boolean,
                          visited: MutableSet<String> = mutableSetOf()): Boolean {
        if (!visited.add(owner)) return false
        val node = read(owner) ?: return false
        if (method && node.methods.any { it.name == name && it.desc == descriptor }) return true
        if (!method && node.fields.any { it.name == name && it.desc == descriptor }) return true
        if (name == "<init>") return false
        return (listOfNotNull(node.superName) + node.interfaces).any { hasMember(it, name, descriptor, method, visited) }
    }

    @Test fun pinnedAdaptersResolveTheirTopOnClassesMethodsAndFields() {
        val anchors = listOf(
            "admob/AdmobInterstitialAdapter", "applovin/ApplovinInterstitialAdapter", "bigo/BigoInterstitialAdapter",
            "kwai/KwaiInterstitialAdapter",
            "mbg/MbgInterstitialAdapter", "pgl/PglInterstitialAdapter", "adx/AdxInterstitialAdapter",
            "taurusx/TaurusxInterstitialAdapter", "unityads/UnityAdsInterstitialAdapter", "vungle/VungleInterstitialAdapter"
        ).map { "com/secmtp/sdk/mediation/adapters/$it" } + "com/alex/AlexMaxInterstitialAdapter"
        assertLinked(anchors) { it.startsWith("com/secmtp/sdk/") || it.startsWith("com/tramini/plugin/") }
    }

    @Test fun bothBigoAdaptersResolveTheSharedSdk() {
        val topOn = "com/secmtp/sdk/mediation/adapters/bigo/BigoInterstitialAdapter"
        val max = "com/applovin/mediation/adapters/BigoAdsMediationAdapter"
        for (adapter in listOf(topOn, max)) {
            assertLinked(listOf(adapter)) { it.startsWith("sg/bigo/ads/") }
        }
    }

    @Test fun bridgeAndAllMaxAdaptersResolveTheirMaxApi() {
        val adapters = listOf("Google", "BigoAds", "Mintegral", "ByteDance", "UnityAds", "Vungle")
            .map { "com/applovin/mediation/adapters/${it}MediationAdapter" }
        for (adapter in adapters + "com/alex/AlexMaxInterstitialAdapter") {
            assertLinked(listOf(adapter)) { it.startsWith("com/applovin/") }
        }
    }

    @Test fun googleAdsAndUnityResolvePinnedTransitiveApis() {
        assertLinked(listOf("com/google/android/gms/ads/MobileAds")) {
            it.startsWith("com/google/android/play/core/hsdp/")
        }
        assertLinked(listOf("com/unity3d/ads/UnityAds")) {
            it.startsWith("com/unity3d/coherence/")
        }
    }

    private fun assertLinked(anchors: List<String>, vendor: (String) -> Boolean) {
        val missing = sortedSetOf<String>()
        var references = 0
        fun checkClass(name: String) {
            if (vendor(name)) {
                references++
                if (read(name) == null) missing += "class $name"
            }
        }
        fun checkType(type: Type) {
            when (type.sort) {
                Type.OBJECT -> checkClass(type.internalName)
                Type.ARRAY -> checkType(type.elementType)
                Type.METHOD -> {
                    type.argumentTypes.forEach(::checkType)
                    checkType(type.returnType)
                }
            }
        }
        for (anchor in anchors) {
            val url = requireNotNull(javaClass.classLoader!!.getResource("$anchor.class")) { "Missing adapter $anchor" }
            val connection = url.openConnection() as JarURLConnection
            connection.useCaches = false
            connection.jarFile.use { jar ->
                for (entry in jar.entries()) {
                    if (!entry.name.endsWith(".class")) continue
                    val node = jar.getInputStream(entry).use { input -> ClassNode().also { ClassReader(input).accept(it, 0) } }
                    listOfNotNull(node.superName).plus(node.interfaces).forEach(::checkClass)
                    node.fields.forEach { checkType(Type.getType(it.desc)) }
                    for (method in node.methods) {
                        checkType(Type.getMethodType(method.desc))
                        for (instruction in method.instructions) when (instruction) {
                            is MethodInsnNode -> if (vendor(instruction.owner)) {
                                references++
                                if (!hasMember(instruction.owner, instruction.name, instruction.desc, true))
                                    missing += "method ${instruction.owner}.${instruction.name}${instruction.desc}"
                            }
                            is FieldInsnNode -> if (vendor(instruction.owner)) {
                                references++
                                if (!hasMember(instruction.owner, instruction.name, instruction.desc, false))
                                    missing += "field ${instruction.owner}.${instruction.name}:${instruction.desc}"
                            }
                            is TypeInsnNode -> if (!instruction.desc.startsWith("[")) checkClass(instruction.desc)
                        }
                    }
                }
            }
        }
        assertTrue("Adapter scan did not exercise vendor API references", references > anchors.size)
        assertTrue("Missing APIs for $anchors:\n${missing.joinToString("\n")}", missing.isEmpty())
    }
}
