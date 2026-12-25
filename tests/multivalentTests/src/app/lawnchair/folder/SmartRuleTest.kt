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
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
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
    fun profileExclusion_onlyAppliesToTheMatchingProfile() {
        val rule = games.withExcluded("shared.package", 10L)

        assertThat(rule.accepts(AppFacts("shared.package", playCategory = ApplicationInfo.CATEGORY_GAME, userSerial = 10L))).isFalse()
        assertThat(rule.accepts(AppFacts("shared.package", playCategory = ApplicationInfo.CATEGORY_GAME, userSerial = 0L))).isTrue()
    }

    @Test
    fun legacyPackageExclusion_remainsGlobalAcrossProfiles() {
        val rule = games.withExcluded("shared.package")

        assertThat(rule.accepts(AppFacts("shared.package", playCategory = ApplicationInfo.CATEGORY_GAME, userSerial = 10L))).isFalse()
        assertThat(rule.accepts(AppFacts("shared.package", playCategory = ApplicationInfo.CATEGORY_GAME, userSerial = 0L))).isFalse()
    }

    @Test
    fun profileExclusions_roundTripAndPreserveLegacyExclusions() {
        val rule = SmartRule(
            category = SmartCategory.GAME,
            excluded = setOf("legacy.package"),
            excludedIdentities = setOf(
                ProfileAppIdentity("shared.package", 10L),
                ProfileAppIdentity("shared.package", 11L),
            ),
        )

        assertThat(SmartRule.fromJson(rule.toJson())).isEqualTo(rule)
        assertThat(SmartRule.fromJson("""{"category":"GAME","excluded":["legacy.package"]}"""))
            .isEqualTo(SmartRule(category = SmartCategory.GAME, excluded = setOf("legacy.package")))
    }

    @Test
    fun learningLiftsOnlyTheReaddedProfilesExclusion() {
        val rule = games.copy(
            excludedIdentities = setOf(
                ProfileAppIdentity("shared.package", 10L),
                ProfileAppIdentity("shared.package", 11L),
            ),
        )

        val learned = rule.learn(listOf(app("shared.package", userSerial = 10L)))

        assertThat(learned.excludedIdentities)
            .containsExactly(ProfileAppIdentity("shared.package", 11L))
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

    private fun app(
        pkg: String,
        label: String = "",
        pot: String? = null,
        userSerial: Long? = null,
    ) = AppFacts(pkg, label, flowerpotCategory = pot, userSerial = userSerial)

    @Test
    fun matchers_flowerpotPackageAndNameEachRecogniseApps() {
        val rule = SmartRule(
            matchers = listOf(
                Matcher.Flowerpot("Music"),
                Matcher.PackagePrefix("com.google"),
                Matcher.NameContains("sketch"),
            ),
        )
        assertThat(rule.accepts(app("x.y", pot = "music"))).isTrue()
        assertThat(rule.accepts(app("com.google.maps"))).isTrue()
        assertThat(rule.accepts(app("com.googleplex"))).isFalse()
        assertThat(rule.accepts(app("a.b", label = "AutoSketch Pro"))).isTrue()
        assertThat(rule.accepts(app("a.b", label = "Notes"))).isFalse()
    }

    @Test
    fun developerMatcher_acceptsOnlyTheSelectedPackagePrefix() {
        val rule = SmartRule(matchers = listOf(Matcher.PackagePrefix("com.example.vendor")))

        assertThat(rule.accepts(app("com.example.vendor.mail"))).isTrue()
        assertThat(rule.accepts(app("com.example.vendor"))).isTrue()
        assertThat(rule.accepts(app("com.example.vendorish.mail"))).isFalse()
    }

    @Test
    fun installDateMatcher_acceptsOnlyAppsInstalledOnOrAfterSelectedDate() {
        val cutoff = 1_700_000_000_000L
        val rule = SmartRule(matchers = listOf(Matcher.InstalledAfter(cutoff)))

        assertThat(rule.accepts(AppFacts("new.app", firstInstallTime = cutoff))).isTrue()
        assertThat(rule.accepts(AppFacts("older.app", firstInstallTime = cutoff - 1))).isFalse()
        assertThat(rule.accepts(AppFacts("unknown.app"))).isFalse()
    }

    @Test
    fun installDateMatcher_roundTripsThroughRuleJson() {
        val rule = SmartRule(matchers = listOf(Matcher.InstalledAfter(1_700_000_000_000L)))

        assertThat(SmartRule.fromJson(rule.toJson())).isEqualTo(rule)
    }

    @Test
    fun matchers_neverOverrideAnExclusion() {
        val rule = SmartRule(matchers = listOf(Matcher.PackagePrefix("com.google")), excluded = setOf("com.google.maps"))
        assertThat(rule.accepts(app("com.google.maps"))).isFalse()
        assertThat(rule.accepts(app("com.google.mail"))).isTrue()
    }

    @Test
    fun json_roundTripsMatchersAndSkipsUnknownOnes() {
        val rule = SmartRule(SmartCategory.GAME, setOf("z"), listOf(Matcher.Flowerpot("Music"), Matcher.NameContains("x")))
        assertThat(SmartRule.fromJson(rule.toJson())).isEqualTo(rule)
        val odd = """{"matchers":[{"type":"bogus","value":"q"},{"type":"package","value":"a.b"}]}"""
        assertThat(SmartRule.fromJson(odd)).isEqualTo(SmartRule(matchers = listOf(Matcher.PackagePrefix("a.b"))))
        assertThat(SmartRule.fromJson("""{"matchers":[]}""")).isNull()
    }

    @Test
    fun learn_needsTwoExamplesAndPrefersFlowerpot() {
        val rule = SmartRule(SmartCategory.GAME)
        assertThat(rule.learn(listOf(app("a.b.c", pot = "Music"))).matchers).isEmpty()
        val byPot = rule.learn(listOf(app("a.b.c", pot = "Music"), app("x.y.z", pot = "Music")))
        assertThat(byPot.matchers).containsExactly(Matcher.Flowerpot("Music"))
        val byVendor = rule.learn(listOf(app("com.acme.one"), app("com.acme.two")))
        assertThat(byVendor.matchers).containsExactly(Matcher.PackagePrefix("com.acme"))
    }

    @Test
    fun learn_liftsTheExclusionOfADroppedApp() {
        val rule = SmartRule(SmartCategory.GAME, setOf("a.b.c", "q"))
        assertThat(rule.learn(listOf(app("a.b.c"))).excluded).containsExactly("q")
    }
}
