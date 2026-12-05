package com.lattice.recovery

import com.lattice.core.data.db.DatabaseKeyLostException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnopenableDatabaseTest {
    @Test fun aLostKeyAnywhereInTheChainIsUnopenable() {
        val wrapped = RuntimeException("Koin could not create", DatabaseKeyLostException("gone"))
        assertTrue(wrapped.isUnopenableDatabase())
    }

    @Test fun sqlCipherWrongKeyErrorIsUnopenable() {
        // What SQLCipher reports when the key unwraps but does not match the database.
        val wrongKey = RuntimeException(
            "outer",
            IllegalStateException("file is not a database (code 26 SQLITE_NOTADB)"),
        )
        assertTrue(wrongKey.isUnopenableDatabase())
    }

    @Test fun otherFailuresAreNot() {
        assertFalse(IllegalStateException("disk I/O error").isUnopenableDatabase())
        assertFalse(RuntimeException(null as String?).isUnopenableDatabase())
    }
}
