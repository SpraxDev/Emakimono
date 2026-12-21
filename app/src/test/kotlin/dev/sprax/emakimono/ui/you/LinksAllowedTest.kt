package dev.sprax.emakimono.ui.you

import android.content.pm.verify.domain.DomainVerificationUserState.DOMAIN_STATE_NONE
import android.content.pm.verify.domain.DomainVerificationUserState.DOMAIN_STATE_SELECTED
import android.content.pm.verify.domain.DomainVerificationUserState.DOMAIN_STATE_VERIFIED
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinksAllowedTest {
    @Test fun allowed_when_www_pixiv_net_is_selected_or_verified() {
        assertTrue(linksAllowed(true, mapOf("www.pixiv.net" to DOMAIN_STATE_SELECTED, "pixiv.net" to DOMAIN_STATE_NONE)))
        assertTrue(linksAllowed(true, mapOf("www.pixiv.net" to DOMAIN_STATE_VERIFIED)))
    }

    @Test fun not_allowed_when_www_pixiv_net_is_not_chosen() {
        assertFalse(linksAllowed(true, mapOf("www.pixiv.net" to DOMAIN_STATE_NONE, "pixiv.net" to DOMAIN_STATE_SELECTED)))
        assertFalse(linksAllowed(true, emptyMap()))
    }

    @Test fun not_allowed_when_link_handling_is_off() {
        assertFalse(linksAllowed(false, mapOf("www.pixiv.net" to DOMAIN_STATE_SELECTED)))
    }
}
