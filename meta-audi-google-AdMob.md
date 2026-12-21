# Google AdMob



Set up the AdMob bidding mediation partner for Audience Network.

## Before you start

- **Meta Audience Network adapter version:** The adapter version must match the first three digits of the Audience Network SDK version. For example, Audience Network SDK 5.9.0 is compatible with adapter 5.9.0.0. The last digit is reserved for adapter versioning if a newer version is available for the same SDK.
- **AdMob Audience Network adapter:** Download the latest AdMob Audience Network adapters ([Android](https://developers.google.com/admob/android/mediation/meta#step_3_import_the_meta_audience_network_sdk_and_adapter) \| [iOS](https://developers.google.com/admob/ios/mediation/meta#step_3_import_the_meta_audience_network_sdk_and_adapter) \| [Unity](https://developers.google.com/admob/unity/mediation/meta#step_3_import_the_meta_audience_network_sdk_and_adapter)).
- **SDK Bidding setup:** Update the Google Mobile Ads SDK, Audience Network SDK, and Adapter to the latest version. Then follow the instructions for Android or iOS to set up SDK bidding. Check compatibility for the Google Mobile Ads SDK, Audience Network SDK, and Adapter in the changelog ([Android](https://developers.google.com/admob/android/mediation/meta#meta-audience-network-android-mediation-adapter-changelog) \| [iOS](https://developers.google.com/admob/ios/mediation/meta#meta-audience-network-ios-mediation-adapter-changelog)).
- **Supported formats:** Banner, Interstitial, Medium Rectangle, Native, Native Banner, Rewarded Video.

## How to set up bidding

See AdMob's guidance on how to set up bidding for [Android](https://developers.google.com/admob/android/mediation/meta) and [iOS](https://developers.google.com/admob/ios/mediation/meta).

### Initialize SDK

1. Initialize the Google Mobile Ads SDK and adapters by following the instructions for [iOS](https://developers.google.com/ad-manager/mobile-ads-sdk/ios/early-access/open-bidding#initialize_the_mobile_ads_sdk) or [Android](https://developers.google.com/admob/android/early-access/open-bidding#initialize_the_mobile_ads_sdk).
1. Wait for the SDK to finish initializing before sending a bid request.
1. Use AdMob's listeners and callback functions to confirm initialization is complete.
1. Make bid requests and load ads.

> **Important:** Wait until the SDK finishes initializing before sending bid requests. If you skip this step, the bid request may be malformed and your requests will appear under an "Unknown" platform in the Monetization Dashboard with a 0 Bid Response.

### Moving from waterfall to bidding

- Use the existing top revenue tag placement for bidding for each ad format and OS.
- In your reporting dashboard, filter by placement type (for example, Rewarded Video) and sort by Estimated Revenue from highest to lowest.
- Choose the placement with the highest revenue for that placement type.
- Use that Placement ID in the AdMob Open Bidding section of your Mediation Group.
- When you convert your top placement to bidding, use that same placement in the Waterfall section below Open Bidding as a default for inventory that is not monetizable through bidding. The mediation platform handles defaulting to waterfall in such cases. The volume of inventory monetized through waterfall depends on the composition of your traffic.

### If you're new to Audience Network

1. Create a new placement in [Monetization Manager](https://business.facebook.com/pub/). Copy the Placement ID for the next steps.
1. Add a new Meta Audience Network Open Bidding entry in your mediation group using the Placement ID.
1. Add a waterfall entry in the mediation group using the same Placement ID.

For instructions on how to generate a System User Access Token for the AdMob Dashboard, see [Generate a System User Access Token](https://developers.facebook.com/docs/audience-network/guides/reporting/system-user).

## Testing

Test your integration before releasing your app. Complete the following steps to load bidding test ads into your app:

- Add your Device ID to the [Testing section](https://developers.facebook.com/documentation/audience-network/setting-up/testing/platform) of your Monetization Dashboard.
- Send a test bid request to Meta using AdMob's Mediation Test Suite ([Android](https://developers.google.com/admob/android/mediation-test-suite) \| [iOS](https://developers.google.com/admob/ios/mediation-test-suite) \| [Unity](https://developers.google.com/admob/unity/mediation-test-suite)).
- (iOS and Unity only) Set Audience Network's [ATE flag](https://developers.facebook.com/documentation/audience-network/setting-up/platform-setup/ios/advertising-tracking-enabled) to `true` for testing.

## Google and Meta format mapping

Note: Applies to both Android and iOS.

| Google Format | Meta Format | Google AdSize (WxH) |
| --- | --- | --- |
| Banner | Banner | 360x0 (Adaptive Banner on Android), 360x61 (Adaptive Banner on iOS) |
| Banner | Banner | 320x50 (BANNER) |
| Banner | Banner | 320x100 (LARGE_BANNER) |
| Banner | Medium Rectangle | 300x250 (MEDIUM_RECTANGLE) |
| Interstitial | Interstitial |  |
| Rewarded Video | Rewarded Video |  |
| Native Advanced | Native |  |
| Native Advanced | Native Banner |  |
| Rewarded Interstitial | Rewarded Interstitial |  |

