package com.odakkilit.app

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Yalnızca siteden indirilen sürümde: İHH'nin kendi Filistin bağış sayfasını tarayıcıda açar. Uygulama para almaz. */
@Composable
fun SupportLink(a: MainActivity) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    Button(
        {
            val url = when (Lang.current(a)) {
                "tr" -> "https://ihh.org.tr/bagis/filistin-gazze"
                "ar" -> "https://ihh.org.tr/ar/donate/palestine-gaza"
                else -> "https://ihh.org.tr/en/donate/palestine-gaza"
            }
            runCatching { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                .onFailure { Toast.makeText(a, a.getString(R.string.toast_app), Toast.LENGTH_LONG).show() }
        },
        Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF007A3D), contentColor = Color.White),
    ) { Text(stringResource(R.string.support), fontWeight = FontWeight.Bold) }
    Text(
        stringResource(R.string.support_note), Modifier.padding(top = 4.dp), textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
    )
}
