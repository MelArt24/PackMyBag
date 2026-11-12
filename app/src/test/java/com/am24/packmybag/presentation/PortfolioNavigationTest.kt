// ChatGPT added these tests, but I'm going to check them later

//package com.am24.packmybag.presentation
//
//import org.junit.Assert.assertEquals
//import org.junit.Assert.assertNotNull
//import org.junit.Assert.assertNull
//import org.junit.Assert.assertTrue
//import org.junit.Test
//
//class PortfolioNavigationTest {
//    @Test
//    fun cashHasNoDetailsDestination() {
//        val dollar = demoHoldings.single { it.symbol == "USD" }
//        assertNull(dollar.type.detailsCategory)
//    }
//
//    @Test
//    fun everyNavigableHoldingHasAPositiveCatalogPrice() {
//        demoHoldings.filter { it.type.detailsCategory != null }.forEach { holding ->
//            val asset = findDemoAsset(holding.symbol)
//            assertNotNull("Missing catalog entry for ${holding.symbol}", asset)
//            assertTrue("Missing price for ${holding.symbol}", (asset?.priceUsdCents ?: 0) > 0)
//        }
//        assertEquals("stocks", PortfolioAssetType.STOCKS.detailsCategory)
//        assertEquals("crypto", PortfolioAssetType.CRYPTO.detailsCategory)
//    }
//
//    @Test
//    fun unknownAssetReturnsNoQuote() {
//        assertNull(findDemoAsset("UNKNOWN"))
//    }
//}
