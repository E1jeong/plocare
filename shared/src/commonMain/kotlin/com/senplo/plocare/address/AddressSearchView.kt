package com.senplo.plocare.address

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Kakao postcode search. [onSelected] gets the chosen road or lot address with the building name,
 * and its five-digit postcode. Shows [fallback] where no web view is implemented or the service cannot be reached; the caller then takes typed input.
 */
@Composable
expect fun AddressSearchView(
    modifier: Modifier = Modifier,
    onSelected: (address: String, postcode: String) -> Unit,
    fallback: @Composable () -> Unit,
)
