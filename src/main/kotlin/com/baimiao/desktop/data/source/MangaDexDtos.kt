package com.baimiao.desktop.data.source

import kotlinx.serialization.Serializable

@Serializable
data class MdMangaListResponse(
    val result: String = "",
    val data: List<MdMangaDto> = emptyList(),
    val limit: Int = 0,
    val offset: Int = 0,
    val total: Int = 0,
)

@Serializable
data class MdMangaResponse(
    val result: String = "",
    val data: MdMangaDto = MdMangaDto(id = ""),
)

@Serializable
data class MdMangaDto(
    val id: String = "",
    val type: String? = null,
    val attributes: MdMangaAttributes = MdMangaAttributes(),
    val relationships: List<MdRelationship> = emptyList(),
)

@Serializable
data class MdMangaAttributes(
    val title: Map<String, String> = emptyMap(),
    val altTitles: List<Map<String, String>> = emptyList(),
    val description: Map<String, String> = emptyMap(),
    val status: String? = null,
    val year: Int? = null,
    val contentRating: String? = null,
    val tags: List<MdTagDto> = emptyList(),
    val availableTranslatedLanguages: List<String> = emptyList(),
    val lastChapter: String? = null,
    val updatedAt: String? = null,
    val originalLanguage: String? = null,
    val followedCount: Int? = null,
)

@Serializable
data class MdTagDto(
    val id: String = "",
    val type: String? = null,
    val attributes: MdTagAttributesDto = MdTagAttributesDto(),
)

@Serializable
data class MdTagAttributesDto(
    val name: Map<String, String> = emptyMap(),
    val group: String? = null,
)

@Serializable
data class MdRelationship(
    val id: String? = null,
    val type: String? = null,
    val attributes: MdRelationshipAttributes? = null,
)

@Serializable
data class MdRelationshipAttributes(
    val fileName: String? = null,
    val name: String? = null,
)

@Serializable
data class MdChapterFeedResponse(
    val result: String = "",
    val data: List<MdChapterDto> = emptyList(),
    val limit: Int = 0,
    val offset: Int = 0,
    val total: Int = 0,
)

@Serializable
data class MdChapterDto(
    val id: String = "",
    val type: String? = null,
    val attributes: MdChapterAttributes = MdChapterAttributes(),
    val relationships: List<MdRelationship> = emptyList(),
)

@Serializable
data class MdChapterAttributes(
    val title: String? = null,
    val volume: String? = null,
    val chapter: String? = null,
    val translatedLanguage: String = "zh",
    val pages: Int = 0,
    val publishAt: String? = null,
    val readableAt: String? = null,
    val externalUrl: String? = null,
)

@Serializable
data class MdAtHomeResponse(
    val result: String = "",
    val baseUrl: String = "",
    val chapter: MdAtHomeChapter = MdAtHomeChapter(),
)

@Serializable
data class MdAtHomeChapter(
    val hash: String = "",
    val data: List<String> = emptyList(),
    val dataSaver: List<String> = emptyList(),
)

@Serializable
data class MdTagListResponse(
    val result: String = "",
    val data: List<MdTagDto> = emptyList(),
)
