package com.example.data

import com.squareup.moshi.Moshi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #141: "top directors" was fed with the first three actors. */
class TmdbCreditsMappingTest {

    private val moshi = Moshi.Builder().build()

    @Test
    fun movieDirectorComesFromTheCrew_notTheCast() {
        val detail = moshi.adapter(TmdbMovieDetail::class.java).fromJson(
            """
            {"id": 27205, "title": "Inception", "overview": null, "release_date": "2010-07-15",
             "poster_path": null, "vote_average": 8.4, "genres": [], "runtime": 148,
             "credits": {
               "cast": [{"id": 1, "name": "Leonardo DiCaprio", "character": "Cobb", "profile_path": null},
                        {"id": 2, "name": "Joseph Gordon-Levitt", "character": "Arthur", "profile_path": null},
                        {"id": 3, "name": "Ken Watanabe", "character": "Saito", "profile_path": null},
                        {"id": 4, "name": "Tom Hardy", "character": "Eames", "profile_path": null}],
               "crew": [{"id": 10, "name": "Hans Zimmer", "job": "Original Music Composer"},
                        {"id": 11, "name": "Christopher Nolan", "job": "Director"},
                        {"id": 11, "name": "Christopher Nolan", "job": "Director"}]
             }}
            """.trimIndent()
        )!!

        assertEquals("Christopher Nolan", detail.credits?.crew.directorNames())
        assertEquals(
            listOf("Leonardo DiCaprio", "Joseph Gordon-Levitt", "Ken Watanabe"),
            detail.credits?.cast.topCastNames()
        )
    }

    @Test
    fun noDirectorInTheCrew_givesNull_notAnActorOrNA() {
        assertNull(listOf(TmdbCrew(1, "Someone", "Producer")).directorNames())
        assertNull((null as List<TmdbCrew>?).directorNames())
    }

    @Test
    fun seriesUseCreators_thenDirectors_thenNetwork() {
        fun tv(createdBy: List<TmdbNamedRef>?, crew: List<TmdbCrew>?, networks: List<TmdbNamedRef>?) = TmdbTvDetail(
            id = 1, name = "S", overview = null, firstAirDate = null, posterPath = null, voteAverage = null,
            genres = null, seasons = null, credits = TmdbCredits(cast = null, crew = crew),
            createdBy = createdBy, networks = networks
        )
        assertEquals(
            "Vince Gilligan",
            tv(listOf(TmdbNamedRef(1, "Vince Gilligan")), null, listOf(TmdbNamedRef(2, "AMC"))).creatorLabel()
        )
        assertEquals("Jane Doe", tv(emptyList(), listOf(TmdbCrew(3, "Jane Doe", "Director")), null).creatorLabel())
        assertEquals("HBO", tv(null, null, listOf(TmdbNamedRef(4, "HBO"))).creatorLabel())
        assertNull(tv(null, null, null).creatorLabel())
    }
}
