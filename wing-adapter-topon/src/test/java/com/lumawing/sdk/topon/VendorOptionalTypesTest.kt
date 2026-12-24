package com.lumawing.sdk.topon

import org.junit.Assert.*
import org.junit.Test
import org.objectweb.asm.ClassReader
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.TypeInsnNode
import java.net.JarURLConnection

/** Re-audit these assumptions before changing the pinned vendor versions. */
class VendorOptionalTypesTest {
    @Test fun onlyTikTokV8CallersReferenceOptionalBillingApis() {
        val path = "com/tiktok/iap/billing/client/"
        val connection = javaClass.classLoader!!.getResource(path + "TTBillingFactory.class")!!
            .openConnection() as JarURLConnection
        connection.useCaches = false
        val callers = connection.jarFile.use { jar ->
            jar.entries().asSequence().filter { it.name.endsWith(".class") }.filter { entry ->
                val bytes = jar.getInputStream(entry).use { it.readBytes() }
                "com/android/billingclient/api/" in String(bytes, Charsets.ISO_8859_1)
            }.map { it.name.removeSuffix(".class") }.toSet()
        }
        val expected = setOf("V8BillingProxy", "V8BillingProxy\$1", "V8BillingProxy\$2",
            "V8BillingProxy\$3", "V8BillingProxy\$5", "V8BillingProxy\$6", "V8ProductDetailCompat")
        assertEquals("Review TikTok's fallback and consumer rules", expected.map { path + it }.toSet(), callers)
    }

    @Test fun pangleMissingTypesAreOnlyInvisibleAnnotations() {
        val render = "Lcom/bytedance/sdk/openadsdk/core/model/NetExtParams\$RenderType;"
        val source = "Lcom/bytedance/sdk/openadsdk/core/settings/TTSdkSettings\$FETCH_REQUEST_SOURCE;"
        // Pangle obfuscates the owners differently on each release. Inspect every referencing class.
        val url = requireNotNull(javaClass.classLoader!!.getResource("com/bytedance/sdk/openadsdk/api/init/PAGSdk.class"))
        val connection = url.openConnection() as JarURLConnection
        connection.useCaches = false
        val owners = connection.jarFile.use { jar ->
            jar.entries().asSequence().filter { it.name.endsWith(".class") }.mapNotNull { entry ->
                val bytes = jar.getInputStream(entry).use { it.readBytes() }
                val text = String(bytes, Charsets.ISO_8859_1)
                if ("NetExtParams\$RenderType" in text || "TTSdkSettings\$FETCH_REQUEST_SOURCE" in text)
                    ClassNode().also { ClassReader(bytes).accept(it, 0) }
                else null
            }.toList()
        }
        assertTrue(owners.flatMap { it.fields }.any { f -> f.desc == "I" && f.invisibleAnnotations.orEmpty().any { it.desc == render } })
        assertTrue(owners.flatMap { it.methods }.any { m ->
            m.invisibleParameterAnnotations?.any { list -> list.orEmpty().any { it.desc == source } } == true
        })
        for (node in owners) {
            for (method in node.methods) {
                for (insn in method.instructions) {
                    val reference = when (insn) {
                        is MethodInsnNode -> insn.owner + insn.desc
                        is FieldInsnNode -> insn.owner + insn.desc
                        is TypeInsnNode -> insn.desc
                        else -> ""
                    }
                    assertFalse(reference.contains("NetExtParams\$RenderType"))
                    assertFalse(reference.contains("TTSdkSettings\$FETCH_REQUEST_SOURCE"))
                }
            }
        }
    }

    @Test fun everyKwaiBridgeInvocationIsInsideAnErrorCatchingRegion() {
        val owner = "com/kwad/sdk/datacollection/KsSafetyPrivateDataController"
        val url = javaClass.classLoader!!.getResource("com/kuaishou/weapon/p0/bf.class")!!
        val connection = url.openConnection() as JarURLConnection
        connection.useCaches = false
        var calls = 0
        val methods = mutableSetOf<String>()
        // Scan the entire vendor jar rather than a hand-picked list of callers.
        connection.jarFile.use { jar ->
            for (entry in jar.entries()) {
                if (!entry.name.endsWith(".class")) continue
                val bytes = jar.getInputStream(entry).use { it.readBytes() }
                if (!String(bytes, Charsets.ISO_8859_1).contains(owner)) continue
                val node = ClassNode().also { ClassReader(bytes).accept(it, 0) }
                for (method in node.methods) {
                    for (insn in method.instructions) {
                        if (insn !is MethodInsnNode || insn.owner != owner) continue
                        val index = method.instructions.indexOf(insn)
                        assertTrue("${node.name}.${method.name}${method.desc} has an unguarded optional call",
                            method.tryCatchBlocks.any { block ->
                                (block.type == null || block.type == "java/lang/Throwable") &&
                                    index >= method.instructions.indexOf(block.start) &&
                                    index < method.instructions.indexOf(block.end)
                            })
                        methods += "${node.name}.${method.name}${method.desc}"
                        calls++
                    }
                }
            }
        }
        assertEquals("Pinned Kwai artifact changed; review before updating rules", 25, methods.size)
        assertTrue(calls > 100)
    }
}
