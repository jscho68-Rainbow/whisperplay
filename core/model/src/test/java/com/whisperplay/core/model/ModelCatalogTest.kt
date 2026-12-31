package com.whisperplay.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogTest {

    @Test
    fun catalogHasUniqueIdsAndSingleRecommendedDefault() {
        val ids = ModelCatalog.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(1, ModelCatalog.all.count { it.recommended })
        assertEquals("small-q5_1", ModelCatalog.findById("unknown").id)
    }

    @Test
    fun allDownloadUrlsUseHttps() {
        assertTrue(ModelCatalog.all.all { it.downloadUrl.startsWith("https://") })
    }
}
