/*
 * Copyright 2026, Lunch Heir
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package app.lawnchair.folder

import android.content.pm.ApplicationInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SmartRuleTest {

    private val games = SmartRule(SmartCategory.GAME)

    @Test
    fun accepts_onlyTheRuleCategory() {
        assertThat(games.accepts("a", ApplicationInfo.CATEGORY_GAME)).isTrue()
        assertThat(games.accepts("a", ApplicationInfo.CATEGORY_AUDIO)).isFalse()
        assertThat(games.accepts("a", ApplicationInfo.CATEGORY_UNDEFINED)).isFalse()
    }

    @Test
    fun accepts_neverAnExcludedPackage() {
        val rule = SmartRule(SmartCategory.GAME, setOf("a"))
        assertThat(rule.accepts("a", ApplicationInfo.CATEGORY_GAME)).isFalse()
        assertThat(rule.accepts("b", ApplicationInfo.CATEGORY_GAME)).isTrue()
    }

    @Test
    fun missing_skipsWhatTheFolderHasAndWhatIsExcluded() {
        val rule = SmartRule(SmartCategory.GAME, setOf("excluded"))
        val candidates = listOf(
            "have" to ApplicationInfo.CATEGORY_GAME,
            "new" to ApplicationInfo.CATEGORY_GAME,
            "excluded" to ApplicationInfo.CATEGORY_GAME,
            "music" to ApplicationInfo.CATEGORY_AUDIO,
            "new" to ApplicationInfo.CATEGORY_GAME,
        )
        assertThat(rule.missing(candidates, setOf("have"))).containsExactly("new")
    }

    @Test
    fun missing_isEmptyOnceEverythingIsInTheFolder() {
        val candidates = listOf("a" to ApplicationInfo.CATEGORY_GAME)
        assertThat(games.missing(candidates, setOf("a"))).isEmpty()
    }

    @Test
    fun withExcluded_remembersThePackageOnce() {
        val once = games.withExcluded("a")
        assertThat(once.excluded).containsExactly("a")
        assertThat(once.withExcluded("a")).isSameInstanceAs(once)
    }

    @Test
    fun json_roundTrips() {
        val rule = SmartRule(SmartCategory.VIDEO, setOf("b", "a"))
        assertThat(SmartRule.fromJson(rule.toJson())).isEqualTo(rule)
    }

    @Test
    fun fromJson_treatsMissingOrDamagedTextAsNoRule() {
        assertThat(SmartRule.fromJson(null)).isNull()
        assertThat(SmartRule.fromJson("")).isNull()
        assertThat(SmartRule.fromJson("not json")).isNull()
        assertThat(SmartRule.fromJson("""{"category":"BOGUS"}""")).isNull()
        assertThat(SmartRule.fromJson("""{"excluded":["a"]}""")).isNull()
    }

    @Test
    fun fromJson_toleratesAMissingExclusionList() {
        assertThat(SmartRule.fromJson("""{"category":"MAPS"}""")).isEqualTo(SmartRule(SmartCategory.MAPS))
    }

    @Test
    fun category_mapsApplicationCategoriesAndNotUndefined() {
        assertThat(SmartCategory.of(ApplicationInfo.CATEGORY_SOCIAL)).isEqualTo(SmartCategory.SOCIAL)
        assertThat(SmartCategory.of(ApplicationInfo.CATEGORY_UNDEFINED)).isNull()
    }
}
