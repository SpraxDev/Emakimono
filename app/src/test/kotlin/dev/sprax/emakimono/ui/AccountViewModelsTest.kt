package dev.sprax.emakimono.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountViewModelsTest {
    private class ScreenViewModel : ViewModel() {
        var cleared = false
        override fun onCleared() { cleared = true }
    }

    private fun ViewModelStore.screen(): ScreenViewModel =
        ViewModelProvider.create(this, viewModelFactory { initializer { ScreenViewModel() } })[ScreenViewModel::class]

    @Test fun log_out_clears_the_accounts_view_models() {
        val accounts = AccountViewModels()
        val before = accounts.storeFor(ACCOUNT).screen()
        accounts.keepOnly(ACCOUNT)
        assertSame(before, accounts.storeFor(ACCOUNT).screen())
        assertFalse(before.cleared)

        accounts.keepOnly(null)

        assertTrue(before.cleared)
        val after = accounts.storeFor(ACCOUNT).screen()
        assertNotSame(before, after)
        assertFalse(after.cleared)
    }

    @Test fun switching_accounts_clears_the_previous_accounts_view_models() {
        val accounts = AccountViewModels()
        val first = accounts.storeFor(ACCOUNT).screen()
        val second = accounts.storeFor(OTHER_ACCOUNT).screen()
        accounts.keepOnly(OTHER_ACCOUNT)
        assertTrue(first.cleared)
        assertFalse(second.cleared)
        assertSame(second, accounts.storeFor(OTHER_ACCOUNT).screen())
    }

    @Test fun only_a_change_away_from_an_account_drops_it() {
        val accounts = AccountViewModels()
        assertEquals(
            listOf(false, false, false, true, false, false, true),
            listOf(null, ACCOUNT, ACCOUNT, null, null, ACCOUNT, OTHER_ACCOUNT).map { accounts.switchTo(it) },
        )
    }

    private companion object {
        const val ACCOUNT = 1L
        const val OTHER_ACCOUNT = 2L
    }
}
