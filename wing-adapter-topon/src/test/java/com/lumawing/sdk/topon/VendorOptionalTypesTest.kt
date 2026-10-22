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
    private fun read(name: String): ClassNode {
        val input = javaClass.classLoader!!.getResourceAsStream("$name.class")!!
        return input.use { ClassNode().also { node -> ClassReader(it).accept(node, 0) } }
    }

    @Test fun pangleMissingTypesAreOnlyInvisibleAnnotations() {
        val model = read("com/bytedance/sdk/openadsdk/core/model/mq")
        val settings = read("com/bytedance/sdk/openadsdk/core/settings/ku")
        val render = "Lcom/bytedance/sdk/openadsdk/core/model/NetExtParams\$RenderType;"
        val source = "Lcom/bytedance/sdk/openadsdk/core/settings/TTSdkSettings\$FETCH_REQUEST_SOURCE;"
        assertTrue(model.fields.any { f -> f.desc == "I" && f.invisibleAnnotations.orEmpty().any { it.desc == render } })
        assertTrue(settings.methods.any { m ->
            m.invisibleParameterAnnotations?.any { list -> list.orEmpty().any { it.desc == source } } == true
        })
        for (node in listOf(model, settings)) {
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
