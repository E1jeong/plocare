package com.senplo.plocare

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.senplo.plocare.navigation.PloCareNavHost
import com.senplo.plocare.network.PloCareApi
import com.senplo.plocare.ui.theme.AppAudience
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme

@Composable
@Preview
fun App(
    onNavHostReady: suspend (NavController) -> Unit = {},
    /** Null runs the Consumer app on sample data (Web demo, or no server address configured). */
    api: PloCareApi? = null,
) {
    var audience by remember { mutableStateOf(AppAudience.USER) }
    val navController = rememberNavController()

    PloCareTheme(audience = audience) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PloCareColor.BrandNavy),
        ) {
            PloCareNavHost(
                navController = navController,
                audience = audience,
                onAudienceChange = { audience = it },
                api = api,
            )
        }
    }
    LaunchedEffect(navController) {
        onNavHostReady(navController)
    }
}
