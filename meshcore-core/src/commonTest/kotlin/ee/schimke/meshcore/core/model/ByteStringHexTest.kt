package ee.schimke.meshcore.core.model

import de.infix.testBalloon.framework.core.testSuite
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.io.bytestring.ByteString

val ByteStringHexTest by testSuite {
  test("hex round trips bytes") {
    val bytes = ByteString(0x00, 0x1f, 0xab.toByte(), 0xff.toByte())
    assertEquals("001fabff", bytes.toHex())
    assertEquals(bytes, byteStringOfHex("001fabff"))
    assertEquals(bytes, byteStringOfHex("0x001FABFF"))
    assertEquals(ByteString(), byteStringOfHex(""))
    assertEquals("", ByteString().toHex())
  }

  test("malformed hex is refused") {
    assertFailsWith<IllegalArgumentException> { byteStringOfHex("abc") }
    assertFailsWith<IllegalArgumentException> { byteStringOfHex("zz") }
  }
}
