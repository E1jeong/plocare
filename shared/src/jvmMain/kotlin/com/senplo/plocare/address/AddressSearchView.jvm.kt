package com.senplo.plocare.address

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
actual fun AddressSearchView(
    modifier: Modifier,
    onSelected: (address: String, postcode: String) -> Unit,
    fallback: @Composable () -> Unit,
) {
    Box(modifier) { fallback() }
}
