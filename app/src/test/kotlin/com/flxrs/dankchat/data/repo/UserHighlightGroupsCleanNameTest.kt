package com.flxrs.dankchat.data.repo

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class UserHighlightGroupsCleanNameTest {
    @Test
    fun `strips leading at sign and separator characters`() {
        assertEquals("forsen", UserHighlightGroupsRepository.cleanUserName("  @forsen  "))
        assertEquals("xqc", UserHighlightGroupsRepository.cleanUserName("x q,c;#|"))
        assertEquals(null, UserHighlightGroupsRepository.cleanUserName(" @ , ; "))
        assertEquals("Some_User123", UserHighlightGroupsRepository.cleanUserName("@Some_User123"))
    }
}
