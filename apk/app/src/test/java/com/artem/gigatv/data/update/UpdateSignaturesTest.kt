package com.artem.gigatv.data.update

import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateSignaturesTest {
    private fun signers(vararg keys: String) = resolveSigners(keys.toList(), emptyList(), emptyList())

    @Suppress("DEPRECATION")
    @Test fun requestCertificateCollectionEvenWhenSigningInfoIsSupported() {
        for (sdk in 24..27) assertEquals(PackageManager.GET_SIGNATURES, updateSignatureFlags(sdk))
        for (sdk in 28..36) {
            val flags = updateSignatureFlags(sdk)
            assertTrue(flags and PackageManager.GET_SIGNATURES != 0)
            assertTrue(flags and PackageManager.GET_SIGNING_CERTIFICATES != 0)
        }
    }

    @Test fun missingSigningInfoOnEitherSideUsesTheLegacyCertificate() {
        val modern = signers("A")
        val legacy = resolveSigners(emptyList(), emptyList(), listOf("A"))
        validateUpdateSigners(modern, legacy)
        validateUpdateSigners(legacy, modern)
        validateUpdateSigners(legacy, legacy)
        assertThrows(IllegalStateException::class.java) { validateUpdateSigners(signers("B"), legacy) }
    }

    @Test fun missingCertificatesAlwaysBlockInstallAndIdentifyTheSource() {
        val none = signers()
        val installed = assertThrows(IllegalStateException::class.java) {
            validateUpdateSigners(none, signers("A"))
        }
        assertTrue(installed.message.orEmpty().contains("установленной"))
        val archive = assertThrows(IllegalStateException::class.java) {
            validateUpdateSigners(signers("A"), none)
        }
        assertTrue(archive.message.orEmpty().contains("скачанного"))
        assertThrows(IllegalStateException::class.java) { validateUpdateSigners(none, none) }
    }

    @Test fun modernMismatchCannotBeOverriddenByMatchingLegacyData() {
        val different = resolveSigners(listOf("B"), emptyList(), listOf("A"))
        assertThrows(IllegalStateException::class.java) { validateUpdateSigners(signers("A"), different) }
    }

    @Test fun rotationIsOnlyAllowedForwardFromTheCurrentlyInstalledKey() {
        val rotated = resolveSigners(emptyList(), listOf("A", "B"), listOf("A"))
        assertEquals(setOf("B"), rotated.current)
        validateUpdateSigners(signers("A"), rotated)
        validateUpdateSigners(rotated, signers("B"))
        assertThrows(IllegalStateException::class.java) { validateUpdateSigners(rotated, signers("A")) }
        val other = resolveSigners(listOf("C"), listOf("A", "C"), listOf("A"))
        assertThrows(IllegalStateException::class.java) { validateUpdateSigners(rotated, other) }
    }

    @Test fun allConcurrentSignersMustMatchInAnyOrder() {
        val installed = signers("A", "B")
        validateUpdateSigners(installed, signers("B", "A"))
        assertThrows(IllegalStateException::class.java) { validateUpdateSigners(installed, signers("A")) }
        assertThrows(IllegalStateException::class.java) { validateUpdateSigners(installed, signers("B", "C")) }
        assertThrows(IllegalStateException::class.java) { validateUpdateSigners(signers("A"), installed) }
    }
}
