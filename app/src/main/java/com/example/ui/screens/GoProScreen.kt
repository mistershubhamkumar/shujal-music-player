package com.example.ui.screens

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.example.pro.ProEntitlement
import com.example.pro.ProLicenseManager
import com.example.pro.ProPlan
import com.example.ui.components.GlassCard
import com.example.ui.components.QrCodeBox
import java.net.URLEncoder

private data class InstalledUpiApp(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?
)

private val COMPARISON_ROWS = listOf(
    Triple("Music Playback", "FREE ✅", "PRO ✅"),
    Triple("Video Playback", "FREE ✅", "PRO ✅"),
    Triple("Background Music", "FREE ✅", "PRO ✅"),
    Triple("Basic Equalizer", "FREE ✅", "PRO ✅"),
    Triple("Advanced Equalizer & Custom", "Locked", "PRO 👑"),
    Triple("Bass Booster & 3D Sound", "Locked", "PRO 👑"),
    Triple("Synchronized Lyrics", "Locked", "PRO 👑"),
    Triple("Floating Dynamic Island", "Locked", "PRO 👑"),
    Triple("Picture-in-Picture & Speed 4x", "Locked", "PRO 👑"),
    Triple("Audio Trimmer & Ringtone", "Locked", "PRO 👑"),
    Triple("Private PIN Vault Folder", "Locked", "PRO 👑"),
    Triple("Video to MP3 & QR Share", "Locked", "PRO 👑"),
    Triple("AMOLED & Premium Themes", "Locked", "PRO 👑"),
    Triple("Advanced Spectrum Visualizer", "Locked", "PRO 👑"),
    Triple("Ad-Free Experience (No Ads)", "Ads Shown", "PRO 👑")
)

@Composable
fun GoProScreen(
    entitlement: ProEntitlement,
    lockedReason: String? = null,
    onActivateCode: (String) -> Pair<Boolean, String>,
    onOpenProTools: () -> Unit,
    onShowMessage: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val primary = MaterialTheme.colorScheme.primary

    var selectedPlan by remember { mutableStateOf(ProPlan.LIFETIME) }
    var codeInput by remember { mutableStateOf("") }
    var activationFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    val configuredUpiId = ProLicenseManager.configuredUpiId
    val buildHasUpi = ProLicenseManager.isUpiConfigured(configuredUpiId)
    var userProvidedUpiId by remember { mutableStateOf("") }
    val activeUpiId = remember(configuredUpiId, buildHasUpi, userProvidedUpiId) {
        when {
            buildHasUpi -> configuredUpiId
            ProLicenseManager.isUpiConfigured(userProvidedUpiId) -> userProvidedUpiId.trim()
            else -> ""
        }
    }
    val hasActiveUpi = activeUpiId.isNotBlank()
    val upiUri = remember(selectedPlan, entitlement.requestId, activeUpiId) {
        if (hasActiveUpi) {
            ProLicenseManager.buildUpiPaymentUri(
                upiId = activeUpiId,
                payeeName = ProLicenseManager.configuredUpiName,
                plan = selectedPlan,
                requestId = entitlement.requestId
            )
        } else ""
    }

    val installedUpiApps = remember(context) {
        runCatching {
            val pm = context.packageManager
            val probeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay?pa=shujal@upi&pn=Shujal&am=1.00&cu=INR"))
            pm.queryIntentActivities(probeIntent, PackageManager.MATCH_DEFAULT_ONLY)
                .distinctBy { it.activityInfo.packageName }
                .map { ri ->
                    val pkg = ri.activityInfo.packageName
                    val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
                    val bmp = runCatching { ri.loadIcon(pm).toBitmap(96, 96).asImageBitmap() }.getOrNull()
                    InstalledUpiApp(packageName = pkg, label = label, icon = bmp)
                }
        }.getOrDefault(emptyList())
    }

    fun openWhatsAppForPaymentAndCode() {
        val msg = "Hi Shubham! I want to pay ₹${selectedPlan.priceInr} for Shujal Music ${selectedPlan.label}.\nMy Request ID: ${entitlement.requestId}\nPlease confirm UPI details / activate my code."
        val encoded = URLEncoder.encode(msg, "UTF-8")
        val waIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/916260273863?text=$encoded"))
        runCatching { context.startActivity(waIntent) }
            .onFailure { onShowMessage("WhatsApp could not be opened. Request ID: ${entitlement.requestId}") }
    }

    fun launchUpiPayment(targetPackage: String? = null) {
        if (!hasActiveUpi) {
            if (targetPackage != null) {
                val launchIntent = context.packageManager.getLaunchIntentForPackage(targetPackage)
                if (launchIntent != null) {
                    runCatching {
                        context.startActivity(launchIntent)
                        onShowMessage("Opened UPI app. Get our UPI ID on WhatsApp if needed!")
                    }.onFailure {
                        openWhatsAppForPaymentAndCode()
                    }
                    return
                }
            }
            val anyUpiChooser = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay"))
            runCatching {
                context.startActivity(Intent.createChooser(anyUpiChooser, "Choose UPI App"))
            }.onFailure {
                openWhatsAppForPaymentAndCode()
            }
            return
        }

        val payIntent = Intent(Intent.ACTION_VIEW, Uri.parse(upiUri)).apply {
            if (targetPackage != null) setPackage(targetPackage)
        }
        runCatching {
            if (targetPackage != null) {
                context.startActivity(payIntent)
            } else {
                context.startActivity(Intent.createChooser(payIntent, "Pay ₹${selectedPlan.priceInr} via UPI"))
            }
        }.onFailure {
            onShowMessage("Could not open UPI app. Try QR or WhatsApp.")
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top Header Bar
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("pro_close_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Close Pro screen")
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.WorkspacePremium, contentDescription = null, tint = Color(0xFFF59E0B))
                        Text(
                            "Shujal Pro",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (entitlement.isPro) Color(0xFF16A34A).copy(alpha = 0.2f)
                                else Color(0xFFF59E0B).copy(alpha = 0.18f)
                            )
                            .border(
                                1.dp,
                                if (entitlement.isPro) Color(0xFF22C55E) else Color(0xFFF59E0B),
                                RoundedCornerShape(999.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = when {
                                entitlement.isPro && entitlement.plan == ProPlan.LIFETIME -> "LIFETIME 👑"
                                entitlement.isPro -> "${entitlement.daysRemaining ?: 30}d LEFT 👑"
                                else -> "FREE PLAN"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (entitlement.isPro) Color(0xFF22C55E) else Color(0xFFF59E0B)
                        )
                    }
                }
            }

            if (!lockedReason.isNullOrBlank() && !entitlement.isPro) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = Color(0xFFF59E0B))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Pro Feature Locked",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    lockedReason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (entitlement.isPro) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF22C55E).copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Verified, contentDescription = null, tint = Color(0xFF22C55E))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Shujal Pro is Active!",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    if (entitlement.plan == ProPlan.LIFETIME) {
                                        "Lifetime Unlimited Pro unlocked • Ad-Free & All Tools Ready"
                                    } else {
                                        "Monthly Pro active (${entitlement.daysRemaining ?: 30} days remaining)"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = onOpenProTools,
                            modifier = Modifier.fillMaxWidth().testTag("open_pro_tools_from_banner")
                        ) {
                            Text("Open Exclusive Pro Tools 👑")
                        }
                    }
                }
            }

            // Pricing Plan Selector
            item {
                Text(
                    "Choose Your Pro Plan",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PlanOptionCard(
                        badge = "🥉 30 DAYS",
                        title = "Monthly Pro",
                        price = "₹1",
                        subtitle = "30 Days All Pro",
                        selected = selectedPlan == ProPlan.MONTHLY,
                        accent = primary,
                        onClick = { selectedPlan = ProPlan.MONTHLY },
                        modifier = Modifier.weight(1f).testTag("plan_monthly")
                    )
                    PlanOptionCard(
                        badge = "🥇 BEST VALUE",
                        title = "Lifetime Pro",
                        price = "₹10",
                        subtitle = "Unlimited Forever",
                        selected = selectedPlan == ProPlan.LIFETIME,
                        accent = Color(0xFFF59E0B),
                        onClick = { selectedPlan = ProPlan.LIFETIME },
                        modifier = Modifier.weight(1f).testTag("plan_lifetime")
                    )
                }
            }

            // Step 1: Pay via Direct UPI App Chooser or QR Code
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Step 1: Pay ₹${selectedPlan.priceInr} via UPI",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Choose your favorite UPI app (Google Pay, PhonePe, Paytm, BHIM) or scan QR to pay directly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))

                    if (hasActiveUpi) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            QrCodeBox(content = upiUri, sizeDp = 176.dp)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "UPI ID: $activeUpiId",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = primary
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                    } else {
                        OutlinedTextField(
                            value = userProvidedUpiId,
                            onValueChange = { userProvidedUpiId = it },
                            label = { Text("Official UPI ID (e.g. name@okaxis)") },
                            placeholder = { Text("Paste UPI ID from WhatsApp if paying via QR") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("manual_upi_input")
                        )
                        Spacer(Modifier.height(10.dp))
                    }

                    if (installedUpiApps.isNotEmpty()) {
                        Text(
                            "Select Your UPI App",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(installedUpiApps, key = { it.packageName }) { app ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(76.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                        .border(1.dp, primary.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                                        .minimumInteractiveComponentSize()
                                        .clickable { launchUpiPayment(app.packageName) }
                                        .padding(vertical = 8.dp, horizontal = 4.dp)
                                        .testTag("upi_app_${app.packageName}")
                                ) {
                                    if (app.icon != null) {
                                        Image(
                                            bitmap = app.icon,
                                            contentDescription = app.label,
                                            modifier = Modifier.size(34.dp).clip(CircleShape)
                                        )
                                    } else {
                                        Icon(
                                            Icons.Rounded.AccountBalanceWallet,
                                            contentDescription = app.label,
                                            tint = primary,
                                            modifier = Modifier.size(32.dp)
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = app.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { launchUpiPayment(null) },
                            modifier = Modifier.weight(1f).testTag("pay_upi_button")
                        ) {
                            Icon(Icons.Rounded.AccountBalanceWallet, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pay ₹${selectedPlan.priceInr} via UPI App")
                        }
                        if (hasActiveUpi) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(activeUpiId))
                                    onShowMessage("Copied UPI ID: $activeUpiId")
                                },
                                modifier = Modifier.testTag("copy_upi_button")
                            ) {
                                Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy ID")
                            }
                        } else {
                            OutlinedButton(
                                onClick = { openWhatsAppForPaymentAndCode() },
                                modifier = Modifier.testTag("get_upi_whatsapp_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Chat, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Get UPI ID")
                            }
                        }
                    }
                }
            }

            // Step 2: Copy Request ID & Send Proof on WhatsApp
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Step 2: Get Your Unique Unlock Code",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Har phone ki alag Request ID hoti hai. Payment ke baad ye Request ID aur screenshot WhatsApp par bhejein — aapko is phone ka unique code mil jayega.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                            .border(1.dp, primary.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Your Device Request ID", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = entitlement.requestId,
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.ExtraBold,
                                color = primary
                            )
                        }
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(entitlement.requestId))
                                onShowMessage("Request ID copied: ${entitlement.requestId}")
                            },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("copy_request_id")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Request ID")
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            val msg = "Hi Shubham! I want to activate Shujal Music ${selectedPlan.label} (₹${selectedPlan.priceInr}).\nMy Request ID: ${entitlement.requestId}\n(Attaching payment screenshot / UTR)"
                            val encoded = URLEncoder.encode(msg, "UTF-8")
                            val waIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/916260273863?text=$encoded"))
                            runCatching { context.startActivity(waIntent) }
                                .onFailure { onShowMessage("WhatsApp could not be opened. Request ID: ${entitlement.requestId}") }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                        modifier = Modifier.fillMaxWidth().testTag("send_whatsapp_proof")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Chat, null, modifier = Modifier.size(18.dp), tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text("Send Proof on WhatsApp", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Step 3: Enter Unlock Code
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Step 3: Enter Pro Unlock Code",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it.uppercase() },
                        label = { Text("Paste Code (PRO-M-... or PRO-L-...)") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth().testTag("pro_code_input")
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            val res = onActivateCode(codeInput)
                            activationFeedback = res
                        },
                        enabled = codeInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().testTag("activate_pro_button")
                    ) {
                        Text("Activate Pro Now 👑", fontWeight = FontWeight.Bold)
                    }

                    activationFeedback?.let { (ok, msg) ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (ok) Color(0xFF22C55E) else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Free vs Pro Comparison Table
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "FREE vs PRO Features",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Feature", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1.4f))
                        Text("Free", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(0.7f), textAlign = TextAlign.Center)
                        Text("Pro 👑", style = MaterialTheme.typography.labelLarge, color = Color(0xFFF59E0B), modifier = Modifier.weight(0.7f), textAlign = TextAlign.End)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    COMPARISON_ROWS.forEach { (feature, freeVal, proVal) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(feature, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1.4f))
                            Text(
                                freeVal,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (freeVal.contains("FREE")) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(0.7f),
                                textAlign = TextAlign.Center
                            )
                            Text(
                                proVal,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (proVal.contains("👑")) Color(0xFFF59E0B) else Color(0xFF16A34A),
                                modifier = Modifier.weight(0.7f),
                                textAlign = TextAlign.End
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanOptionCard(
    badge: String,
    title: String,
    price: String,
    subtitle: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(
                if (selected) Brush.verticalGradient(listOf(accent.copy(alpha = 0.22f), accent.copy(alpha = 0.08f)))
                else Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)
                    )
                )
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) accent else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(badge, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = accent)
            if (selected) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = accent, modifier = Modifier.size(16.dp))
            }
        }
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(price, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold, color = accent)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
