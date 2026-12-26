package com.odakkilit.app

import android.app.Activity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams

/** İsteğe bağlı tek seferlik bağış (Google Play Faturalandırma). Hiçbir özelliği açıp kapatmaz. */
class Donation(private val activity: Activity) {
    data class Product(val id: String, val fallbackPrice: String)

    companion object {
        val PRODUCTS = listOf(Product("bagis_1", "1 TL"), Product("bagis_5", "5 TL"), Product("bagis_10", "10 TL"))
    }

    var details by mutableStateOf<Map<String, ProductDetails>>(emptyMap()); private set
    var message by mutableStateOf<String?>(null); private set
    private var wanted: String? = null
    private var connecting = false

    private val client = BillingClient.newBuilder(activity)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .setListener { result, purchases ->
            when (result.responseCode) {
                BillingResponseCode.OK -> purchases?.forEach(::consume)
                BillingResponseCode.USER_CANCELED -> say(null)
                else -> say("Bağış tamamlanamadı. Kartınızdan ücret alınmadıysa tekrar deneyebilirsiniz.")
            }
        }.build()

    private fun say(text: String?) = activity.runOnUiThread { message = text }

    fun connect() {
        if (connecting || details.isNotEmpty()) return
        connecting = true
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingServiceDisconnected() { connecting = false }
            override fun onBillingSetupFinished(result: BillingResult) {
                connecting = false
                if (result.responseCode == BillingResponseCode.OK) load() else unavailable()
            }
        })
    }

    private fun unavailable() {
        if (wanted != null) say("Bağış, uygulamanın Google Play'den yüklenen sürümünde yapılabilir.")
        wanted = null
    }

    private fun load() {
        val params = QueryProductDetailsParams.newBuilder().setProductList(PRODUCTS.map {
            QueryProductDetailsParams.Product.newBuilder().setProductId(it.id).setProductType(BillingClient.ProductType.INAPP).build()
        }).build()
        client.queryProductDetailsAsync(params) { _, result ->
            activity.runOnUiThread {
                details = result.productDetailsList.associateBy { it.productId }
                val w = wanted
                if (w != null) { if (details.containsKey(w)) give(w) else unavailable() }
            }
        }
        // Yarım kalmış bir ödeme varsa tamamlanır, böylece aynı tutar yeniden bağışlanabilir.
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()) { _, list ->
            list.forEach(::consume)
        }
    }

    fun give(id: String) {
        message = null
        val d = details[id]
        if (d == null) {
            wanted = id
            connect()
            return
        }
        wanted = null
        client.launchBillingFlow(
            activity,
            BillingFlowParams.newBuilder().setProductDetailsParamsList(
                listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build())
            ).build(),
        )
    }

    private fun consume(p: Purchase) {
        if (p.purchaseState != Purchase.PurchaseState.PURCHASED) return say("Ödemeniz onay bekliyor.")
        client.consumeAsync(ConsumeParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { r, _ ->
            if (r.responseCode == BillingResponseCode.OK) say("Bağışınız ulaştı. Çok teşekkür ederiz!")
        }
    }

    fun close() = client.endConnection()
}
