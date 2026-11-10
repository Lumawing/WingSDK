package com.lumawing.sdk.topon;

import com.secmtp.sdk.core.api.ATAdInfo;

/** Test-only vendor value fixture. Unused vendor fields deliberately remain unknown. */
public final class TestAdInfo extends ATAdInfo {
    public double ecpm = 2, usdEcpm = 2;
    public Double publisherRevenue = 0.002, usdRevenue = 0.002;
    public String currency = "USD", showId = "show", actualPlacement = "actual", precision = "estimated";
    public boolean failLegacy, failPublic, failUsd, failPrecision;
    public int publicReads;
    @Override public int getNetworkFirmId() { return 2; }
    @Override public java.lang.String getAdsourceId() { return null; }
    @Override public int getAdsourceIndex() { return 0; }
    @Override public double getEcpm() { if (failLegacy) throw new IllegalStateException("legacy"); return ecpm; }
    @Override public double getEcpm(com.secmtp.sdk.core.api.ATAdConst.CURRENCY p0) { return usdEcpm; }
    @Override public double getEcpmWithCurrency(com.secmtp.sdk.core.api.ATAdConst.CURRENCY p0) { return 0; }
    @Override public java.lang.String getEncEcpmInfo() { return null; }
    @Override public java.lang.String getRmbEncEcpmInfo() { return null; }
    @Override public int getSecretId() { return 0; }
    @Override public int isHeaderBiddingAdsource() { return 0; }
    @Override public java.lang.String getShowId() { return showId; }
    @Override public java.lang.Double getPublisherRevenue() { publicReads++; if (failPublic) throw new IllegalStateException("public"); return publisherRevenue; }
    @Override public java.lang.Double getPublisherRevenue(com.secmtp.sdk.core.api.ATAdConst.CURRENCY p0) { if (failUsd) throw new IllegalStateException("conversion"); return usdRevenue; }
    @Override public java.lang.String getCurrency() { return currency; }
    @Override public java.lang.String getCountry() { return null; }
    @Override public java.lang.String getTopOnPlacementId() { return actualPlacement; }
    @Override public java.lang.String getTopOnAdFormat() { return null; }
    @Override public java.lang.String getPlacementId() { return actualPlacement; }
    @Override public java.lang.String getFormat() { return null; }
    @Override public java.lang.String getEcpmPrecision() { if (failPrecision) throw new IllegalStateException("precision"); return precision; }
    @Override public java.lang.String getAdNetworkType() { return null; }
    @Override public java.lang.String getNetworkPlacementId() { return "network-unit"; }
    @Override public int getEcpmLevel() { return 0; }
    @Override public int getSegmentId() { return 0; }
    @Override public java.lang.String getScenarioId() { return null; }
    @Override public java.lang.String getScenarioRewardName() { return null; }
    @Override public int getScenarioRewardNumber() { return 0; }
    @Override public java.lang.String getSubChannel() { return null; }
    @Override public java.lang.String getChannel() { return null; }
    @Override public java.lang.String getCustomRule() { return null; }
    @Override public java.util.Map<java.lang.String, java.lang.Object> getExtInfoMap() { return null; }
    @Override public java.lang.String getRewardUserCustomData() { return null; }
    @Override public java.util.Map<java.lang.String, java.lang.Object> getLocalExtra() { return null; }
    @Override public java.lang.String getTpBidId() { return null; }
    @Override public int getABTestId() { return 0; }
    @Override public int getDismissType() { return 0; }
    @Override public int getPlacementType() { return 0; }
    @Override public java.lang.String getSharedPlacementId() { return null; }
    @Override public double getBidFloor() { return 0; }
    @Override public java.lang.String getWaterfallId() { return null; }
    @Override public com.secmtp.sdk.core.basead.adx.api.IATAdxHandler getAdxHandler() { return null; }
    @Override public int getAdSourceAdType() { return 3; }
    @Override public java.lang.String getAdSourceCustomExt() { return null; }
    @Override public java.lang.String getNetworkName() { return "Network"; }
    @Override public java.lang.String getShowCustomExt() { return null; }
    @Override public java.util.Map<java.lang.String, java.lang.String> getUrlTagParams() { return null; }
    @Override public java.lang.String getRequestId() { return null; }
    @Override public int getBidType() { return 0; }
    @Override public com.secmtp.sdk.core.api.ATCustomContentResult getCustomContentResult() { return null; }
}
