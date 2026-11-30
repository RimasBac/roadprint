package com.rimasbac.roadprint.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.core.TripRow
import com.rimasbac.roadprint.design.Tokens

@Composable
fun TripsScreen(refresh: Int, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    var rows by remember { mutableStateOf<List<TripRow>?>(null) }
    var unit by remember { mutableStateOf("km") }
    LaunchedEffect(refresh) {
        unit = CoreRepo.unit()
        rows = runCatching { CoreRepo.list() }.getOrDefault(emptyList())
    }
    val list = rows ?: return
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(Tokens.Space.xl.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.trips_empty), color = Tokens.Night.textSecondary, textAlign = TextAlign.Center)
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(Tokens.Space.screenMargin.dp),
        verticalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp),
    ) {
        items(list, key = { it.id }) { row ->
            Column(
                Modifier.fillMaxWidth()
                    .background(Tokens.Night.card, RoundedCornerShape(Tokens.Radius.card.dp))
                    .clickable { onOpen(row.id) }
                    .padding(Tokens.Space.l.dp),
            ) {
                Text(Format.distance(context, row.distance, unit), color = Tokens.Night.text, fontSize = 22.sp)
                Text(Format.date(row.startedAtMs), color = Tokens.Night.textSecondary, fontSize = 13.sp)
                if (row.places.isNotEmpty()) {
                    Text(row.places.joinToString(" · "), color = Tokens.Night.textSecondary, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
