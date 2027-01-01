package com.whisperplay.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogTest {

    @Test
    fun catalogHasUniqueIdsAndBothEngineFamilies() {
        val ids = ModelCatalog.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ModelCatalog.senseVoiceModels.isNotEmpty())
        assertTrue(ModelCatalog.whisperModels.isNotEmpty())
        assertEquals("small-q5_1", ModelCatalog.findById("unknown").id)
        assertEquals("sensevoice-int8", ModelCatalog.findById("sensevoice-int8").id)
    }

    @Test
    fun allDownloadUrlsUseHttps() {
        assertTrue(ModelCatalog.all.all { it.downloadUrl.startsWith("https://") })
        assertTrue(
            ModelCatalog.all.flatMap { it.extraFiles }.all { it.downloadUrl.startsWith("https://") },
        )
    }
}
