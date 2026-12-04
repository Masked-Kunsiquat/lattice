package com.lattice.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.lattice.core.ui.theme.LatticeTheme

/** The shared root. A placeholder until the navigation shell lands. */
@Composable
fun App(modifier: Modifier = Modifier) {
    LatticeTheme {
        Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(contentAlignment = Alignment.Center) {
                Text("Lattice", style = MaterialTheme.typography.headlineLarge)
            }
        }
    }
}
