package com.rimasbac.roadprint.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.rimasbac.roadprint.BuildConfig
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.design.Tokens
import kotlinx.coroutines.launch

@Composable
fun YouScreen(onSampleAdded: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var unit by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { unit = CoreRepo.unit() }

    Column(Modifier.fillMaxSize().padding(Tokens.Space.screenMargin.dp), verticalArrangement = Arrangement.spacedBy(Tokens.Space.l.dp)) {
        Text(stringResource(R.string.you_units), color = Tokens.Night.text)
        Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
            for (code in listOf("km", "mi")) {
                FilterChip(
                    selected = unit == code,
                    onClick = { CoreRepo.setUnit(code); unit = code },
                    label = { Text(stringResource(if (code == "mi") R.string.unit_mi else R.string.unit_km)) },
                )
            }
        }
        Text(stringResource(R.string.you_credits), color = Tokens.Night.textSecondary)
        Text(stringResource(R.string.you_version, BuildConfig.VERSION_NAME), color = Tokens.Night.textSecondary)
        if (BuildConfig.DEBUG && Samples.available(context)) {
            OutlinedButton(onClick = {
                scope.launch {
                    val id = Samples.add(context)
                    Toast.makeText(context, R.string.you_sample_added, Toast.LENGTH_SHORT).show()
                    if (id != null) onSampleAdded(id)
                }
            }) { Text(stringResource(R.string.you_add_sample)) }
        }
    }
}
