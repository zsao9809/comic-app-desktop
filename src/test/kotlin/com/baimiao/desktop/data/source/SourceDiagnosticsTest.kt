package com.baimiao.desktop.data.source

import com.baimiao.desktop.core.model.SourceEndpointKind
import com.baimiao.desktop.core.model.SourceEndpointProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceDiagnosticsTest {

    private fun assertCommonShape(endpoints: List<SourceEndpointProbe>) {
        assertTrue(endpoints.isNotEmpty())
        assertEquals(endpoints.size, endpoints.map { it.id }.toSet().size)
        endpoints.forEach { endpoint ->
            assertTrue(endpoint.id.isNotBlank())
            assertTrue(endpoint.name.isNotBlank())
            assertTrue(endpoint.url.isNotBlank())
        }
        assertTrue(endpoints.any { it.kind == SourceEndpointKind.API })
        assertTrue(endpoints.any { it.kind == SourceEndpointKind.IMAGE })
    }

    @Test
    fun dongmanDiagnosticEndpointsExposeRankingDailyAndLanguageHeaders() {
        val endpoints = DongmanSource().diagnosticEndpoints()
        assertCommonShape(endpoints)

        val ranking = endpoints.firstOrNull { it.url.contains("/ranking") }
        assertTrue("Missing ranking endpoint", ranking != null)
        assertEquals(SourceEndpointKind.API, ranking!!.kind)
        assertTrue(ranking.headers["Accept-Language"]?.isNotBlank() == true)

        val daily = endpoints.firstOrNull { it.url.contains("/dailySchedule") }
        assertTrue("Missing dailySchedule endpoint", daily != null)
        assertEquals(SourceEndpointKind.API, daily!!.kind)
        assertTrue(daily.headers["Accept-Language"]?.isNotBlank() == true)
    }

    @Test
    fun mangadexDiagnosticEndpointsExposeApiTagsAndUploadsNote() {
        val endpoints = MangaDexSource().diagnosticEndpoints()
        assertCommonShape(endpoints)

        val list = endpoints.firstOrNull { it.url.contains("/manga?limit=1") }
        assertTrue("Missing /manga?limit=1 endpoint", list != null)
        assertEquals(SourceEndpointKind.API, list!!.kind)

        val tags = endpoints.firstOrNull { it.url.endsWith("/manga/tag") }
        assertTrue("Missing /manga/tag endpoint", tags != null)
        assertEquals(SourceEndpointKind.API, tags!!.kind)

        val uploads = endpoints.firstOrNull { it.url.contains("uploads.mangadex.org") }
        assertTrue("Missing uploads image endpoint", uploads != null)
        assertEquals(SourceEndpointKind.IMAGE, uploads!!.kind)
        assertTrue(uploads.note?.contains("@Home") == true)
    }
}
