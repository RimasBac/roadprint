package com.rimasbac.roadprint.pro

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.core.contract.HeatScene
import com.rimasbac.roadprint.design.LocalPalette
import com.rimasbac.roadprint.design.PrimaryButton
import com.rimasbac.roadprint.design.TabGlyph
import com.rimasbac.roadprint.design.TabIcon
import com.rimasbac.roadprint.design.TokenText
import com.rimasbac.roadprint.design.Tokens
import com.rimasbac.roadprint.design.style
import com.rimasbac.roadprint.ui.HeatMapCanvas
import com.rimasbac.roadprint.ui.RoadPrintTheme
import kotlinx.coroutines.launch

/**
 * The Pro paywall (iOS PaywallSheet; plan §8, SCREENS.md), the same screen as on iPhone: the driver's own map as the
 * art, the benefits, Yearly preselected, the buy button with the price after the trial next to it, Restore, the
 * renewal terms, Terms and Privacy. Always night. It closes by itself once the driver is Pro.
 */
@Composable
fun Paywall(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        RoadPrintTheme(forceNight = true) { PaywallContent(onDismiss) }
    }
}

@Composable
private fun PaywallContent(onDismiss: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isPro by Pro.isPro.collectAsState()
    val offers by Pro.offers.collectAsState()
    val failed by Pro.offersFailed.collectAsState()
    val working by Pro.isWorking.collectAsState()
    val error by Pro.errorMessage.collectAsState()
    var selected by remember { mutableStateOf(PurchaseOffer.Period.YEARLY) }
    var art by remember { mutableStateOf<HeatScene?>(null) }

    val yearly = offers.firstOrNull { it.period == PurchaseOffer.Period.YEARLY }
    val monthly = offers.firstOrNull { it.period == PurchaseOffer.Period.MONTHLY }
    val chosen = if (selected == PurchaseOffer.Period.YEARLY) yearly ?: monthly else monthly ?: yearly
    val nothingToRestore = stringResource(R.string.nothing_to_restore)

    LaunchedEffect(Unit) {
        Pro.clearError()
        Pro.loadOffers()
    }
    LaunchedEffect(isPro) { if (isPro) onDismiss() }

    BoxWithConstraints(Modifier.fillMaxSize().background(p.background).testTag("paywall")) {
        val widthDp = maxWidth.value.toDouble()
        // The art is every trip, whatever the driver's tier, as on iOS (HeatMapView of all stored trips).
        LaunchedEffect(widthDp) {
            art = runCatching { CoreRepo.myMap("""{"period":"allTime"}""", true, widthDp) }.getOrNull()?.heat
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Tokens.Space.xl.dp)) {
            Art(art)
            Spacer(Modifier.height(Tokens.Space.m.dp))
            Column(
                Modifier.padding(horizontal = Tokens.Space.screenMargin.dp),
                verticalArrangement = Arrangement.spacedBy(Tokens.Space.l.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
                    TokenText(stringResource(R.string.roadprint_pro), Tokens.Type.screenTitle)
                    TokenText(stringResource(R.string.paywall_subtitle), Tokens.Type.subtitle, p.textSecondary)
                }
                Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
                    Benefit(Glyph.Map, stringResource(R.string.paywall_benefit_map))
                    Benefit(Glyph.Filter, stringResource(R.string.paywall_benefit_filters))
                    Benefit(Glyph.Video, stringResource(R.string.paywall_benefit_video))
                    Benefit(Glyph.Terrain, stringResource(R.string.paywall_benefit_terrain))
                }
                if (offers.isEmpty()) {
                    TokenText(stringResource(if (failed) R.string.pro_unavailable else R.string.paywall_loading),
                        Tokens.Type.body, p.textSecondary, Modifier.testTag("paywallUnavailable"))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp)) {
                        yearly?.let {
                            PlanRow(it, stringResource(R.string.plan_yearly),
                                detail = if (it.hasFreeTrial) stringResource(R.string.plan_free_trial) else null,
                                badge = stringResource(R.string.plan_best_value), selected = chosen?.id == it.id,
                                tag = "paywallYearly") { selected = it.period }
                        }
                        monthly?.let {
                            PlanRow(it, stringResource(R.string.plan_monthly),
                                detail = if (it.hasFreeTrial) stringResource(R.string.plan_free_trial) else null, badge = null,
                                selected = chosen?.id == it.id, tag = "paywallMonthly") { selected = it.period }
                        }
                    }
                    PrimaryButton(
                        stringResource(if (chosen?.hasFreeTrial == true) R.string.paywall_start_trial else R.string.continue_button),
                        Modifier.testTag("paywallBuy"),
                        enabled = !working && chosen != null,
                    ) {
                        val activity = context.activity() ?: return@PrimaryButton
                        chosen?.let { offer -> scope.launch { Pro.purchase(activity, offer) } }
                    }
                    chosen?.let { offer ->
                        // Google Play (as App Review 3.1.2): the price after the trial sits next to the buy button.
                        val terms = when {
                            offer.hasFreeTrial && offer.period == PurchaseOffer.Period.YEARLY ->
                                stringResource(R.string.paywall_terms_trial, offer.price)
                            offer.hasFreeTrial -> stringResource(R.string.paywall_terms_trial_monthly, offer.price)
                            offer.period == PurchaseOffer.Period.YEARLY -> stringResource(R.string.paywall_terms_yearly, offer.price)
                            else -> stringResource(R.string.paywall_terms_monthly, offer.price)
                        }
                        TokenText(terms, Tokens.Type.statLabel, p.textSecondary,
                            Modifier.fillMaxWidth().testTag("paywallPriceTerms"), align = TextAlign.Center)
                    }
                }
                error?.let { TokenText(it, Tokens.Type.statLabel, p.textSecondary, Modifier.testTag("paywallError")) }
                Column(verticalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp)) {
                    Box(
                        Modifier.defaultMinSize(minHeight = Tokens.Size.minTouch.dp)
                            .clickable(enabled = !working, role = Role.Button) { scope.launch { Pro.restore(nothingToRestore) } }
                            .testTag("paywallRestore"),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        TokenText(stringResource(R.string.restore_purchases), Tokens.Type.body)
                    }
                    TokenText(stringResource(R.string.paywall_legal), Tokens.Type.statLabel, p.textSecondary,
                        Modifier.testTag("paywallLegal"))
                    Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Space.xl.dp)) {
                        Link(stringResource(R.string.terms_of_use)) { openUrl(context, Pro.TERMS_URL) }
                        Link(stringResource(R.string.paywall_privacy)) { openUrl(context, Pro.PRIVACY_URL) }
                    }
                }
            }
        }
        CloseButton(Modifier.align(Alignment.TopEnd).padding(Tokens.Space.m.dp), onDismiss)
    }
}

/** The driver's map, edge to edge, 240 high; a map symbol on a card before there is a trip. */
@Composable
private fun Art(heat: HeatScene?) {
    val p = LocalPalette.current
    Box(
        Modifier.fillMaxWidth().height(240.dp).clipToBounds().semantics { hideFromAccessibility() },
        contentAlignment = Alignment.Center,
    ) {
        if (heat == null || heat.lines.isEmpty()) {
            Box(Modifier.fillMaxSize().background(p.card), contentAlignment = Alignment.Center) {
                TabGlyph(TabIcon.Map, p.accentText, 44.dp)
            }
        } else {
            HeatMapCanvas(heat, Modifier.fillMaxSize(), description = "")
        }
    }
}

@Composable
private fun Benefit(glyph: Glyph, text: String) {
    val p = LocalPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(24.dp).semantics { hideFromAccessibility() }, contentAlignment = Alignment.Center) {
            BenefitGlyph(glyph, p.accentText)
        }
        TokenText(text, Tokens.Type.body, modifier = Modifier.weight(1f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanRow(offer: PurchaseOffer, title: String, detail: String?, badge: String?, selected: Boolean, tag: String,
                    onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Tokens.Radius.card.dp)
    val price = stringResource(if (offer.period == PurchaseOffer.Period.YEARLY) R.string.plan_price_year else R.string.plan_price_month, offer.price)
    Row(
        Modifier.fillMaxWidth()
            .defaultMinSize(minHeight = Tokens.Size.minTouch.dp)
            .clip(shape)
            .background(p.card, shape)
            .border(if (selected) 2.dp else 1.dp, if (selected) p.accentText else p.border, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .testTag(tag)
            .padding(Tokens.Space.l.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Tokens.Space.m.dp),
    ) {
        RadioGlyph(selected)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // On a narrow phone the badge moves under the title instead of breaking up.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Tokens.Space.s.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
                itemVerticalAlignment = Alignment.CenterVertically) {
                Text(title, color = p.text, style = Tokens.Type.body.style().copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1, softWrap = false)
                badge?.let {
                    Text(it, color = p.buttonPrimaryLabel, maxLines = 1, softWrap = false,
                        style = Tokens.Type.statLabel.style().copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.background(p.buttonPrimary, CircleShape).padding(horizontal = Tokens.Space.s.dp, vertical = 2.dp))
                }
            }
            detail?.let { TokenText(it, Tokens.Type.statLabel, p.textSecondary) }
        }
        TokenText(price, Tokens.Type.body)
    }
}

/** iOS largecircle.fill.circle when selected, circle when not. */
@Composable
private fun RadioGlyph(selected: Boolean) {
    val p = LocalPalette.current
    val color = if (selected) p.accentText else p.textSecondary
    Canvas(Modifier.size(22.dp)) {
        val r = size.minDimension / 2
        drawCircle(color, r - 1.dp.toPx(), style = Stroke(1.6.dp.toPx()))
        if (selected) drawCircle(color, r * 0.55f)
    }
}

@Composable
private fun Link(label: String, onClick: () -> Unit) {
    Box(Modifier.defaultMinSize(minHeight = Tokens.Size.minTouch.dp).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.CenterStart) {
        TokenText(label, Tokens.Type.statLabel)
    }
}

/** The round close button over the art (iOS xmark on ultraThinMaterial). */
@Composable
private fun CloseButton(modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val label = stringResource(R.string.close)
    Box(
        modifier.size(Tokens.Size.minTouch.dp)
            .background(p.card.copy(alpha = 0.8f), CircleShape)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag("paywallClose"),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(14.dp)) {
            val s = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
            drawLine(p.text, Offset.Zero, Offset(size.width, size.height), s.width, StrokeCap.Round)
            drawLine(p.text, Offset(size.width, 0f), Offset(0f, size.height), s.width, StrokeCap.Round)
        }
    }
}

private enum class Glyph { Map, Filter, Video, Terrain }

/** The benefit symbols (iOS map, line.3.horizontal.decrease.circle, play.rectangle, mountain.2). */
@Composable
private fun BenefitGlyph(glyph: Glyph, color: Color) {
    if (glyph == Glyph.Map) {
        TabGlyph(TabIcon.Map, color, 22.dp)
        return
    }
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val line = Stroke(w * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (glyph) {
            Glyph.Filter -> {
                drawCircle(color, w * 0.44f, Offset(w / 2, w / 2), style = line)
                drawLine(color, Offset(w * 0.28f, w * 0.36f), Offset(w * 0.72f, w * 0.36f), line.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.35f, w * 0.5f), Offset(w * 0.65f, w * 0.5f), line.width, StrokeCap.Round)
                drawLine(color, Offset(w * 0.42f, w * 0.64f), Offset(w * 0.58f, w * 0.64f), line.width, StrokeCap.Round)
            }
            Glyph.Video -> {
                drawRoundRect(color, Offset(w * 0.06f, w * 0.18f), Size(w * 0.88f, w * 0.64f),
                    androidx.compose.ui.geometry.CornerRadius(w * 0.12f), style = line)
                drawPath(Path().apply { moveTo(w * 0.42f, w * 0.36f); lineTo(w * 0.64f, w * 0.5f); lineTo(w * 0.42f, w * 0.64f); close() }, color)
            }
            Glyph.Terrain -> {
                drawPath(Path().apply {
                    moveTo(w * 0.04f, w * 0.82f); lineTo(w * 0.36f, w * 0.26f); lineTo(w * 0.56f, w * 0.6f)
                    lineTo(w * 0.7f, w * 0.42f); lineTo(w * 0.96f, w * 0.82f); close()
                }, color, style = line)
            }
            Glyph.Map -> Unit
        }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** Terms and Privacy open in the browser; Google Play's subscription page opens the Play Store. */
fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
