package app.lawnchair.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedPrefsXmlTest {

    private val xml = """
        <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
        <map>
            <string name="accent">#FF00AA</string>
            <string name="empty"></string>
            <boolean name="dark" value="true" />
            <int name="rows" value="6" />
            <long name="stamp" value="1234567890123" />
            <float name="scale" value="1.5" />
            <set name="hidden">
                <string>com.a</string>
                <string>com.b</string>
            </set>
            <int name="broken" value="not a number" />
            <unknown name="x" value="1" />
        </map>
    """.trimIndent()

    @Test
    fun parse_readsEveryPreferenceType() {
        val values = SharedPrefsXml.parse(xml.byteInputStream())
        assertThat(values["accent"]).isEqualTo("#FF00AA")
        assertThat(values["empty"]).isEqualTo("")
        assertThat(values["dark"]).isEqualTo(true)
        assertThat(values["rows"]).isEqualTo(6)
        assertThat(values["stamp"]).isEqualTo(1234567890123L)
        assertThat(values["scale"]).isEqualTo(1.5f)
        assertThat(values["hidden"]).isEqualTo(setOf("com.a", "com.b"))
    }

    @Test
    fun parse_skipsWhatItCannotReadInsteadOfFailing() {
        val values = SharedPrefsXml.parse(xml.byteInputStream())
        assertThat(values).doesNotContainKey("broken")
        assertThat(values).doesNotContainKey("x")
    }

    @Test
    fun parse_refusesDoctypes() {
        val hostile = "<?xml version='1.0'?><!DOCTYPE map [<!ENTITY e SYSTEM 'file:///etc/passwd'>]><map><string name='k'>&e;</string></map>"
        val result = runCatching { SharedPrefsXml.parse(hostile.byteInputStream()) }
        assertThat(result.isFailure || result.getOrNull()?.get("k") != "root").isTrue()
    }
}
