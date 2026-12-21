# Get Started with Android



**Warning:** **Audience Network is bidding only**

Audience Network exclusively uses bidding to serve ads in iOS and Android apps.

### Meta Audience Network enables you to monetize your Android apps using Facebook ads. This guide walks you through every step required to integrate the SDK.

## Prerequisites

Make sure you have [Android Studio installed](https://developer.android.com/studio/install.html).

#### [Step 1: Creating a New Project](#creating)
#### [Step 2: Including the SDK](#including)
#### [Step 3: Integration Error Mode (optional)](#error-mode)

## Code Sample

Java and Kotlin code samples are available in our [GitHub repository](https://github.com/fbsamples/audience-network/tree/main/samples/android).

## Step 1: Creating a New Project {#creating}

**Warning:** If you already have an existing project where you want to integrate Audience Network, you can skip this step.

Open Android Studio and select **New Project**.

Select a Empty Activity to add it to your project and then click **Next**.

Give your project a name and provide your company's domain.
The Package name serves as your app's unique identifier if you choose to publish it on the Google Play Store.

Configure the minimum Android SDK version. Audience Network requires `API 21` or higher. The following example uses `API 24`.

## Step 2: Including the SDK {#including}
The Audience Network SDK is bundled as part of the Facebook SDK. Complete the following steps to download and add it to your project:

##### Using Gradle

Add the following implementation statement to your app-level build.gradle file (not the project-level one) to pull in the latest Audience Network SDK:

```
dependencies {
implementation 'com.facebook.android:audience-network-sdk:6.+'
}
```

The SDK uses the AndroidX Browser library (`androidx.browser:browser:1.9.0`) for Chrome Custom Tabs. With Gradle or Maven it is included automatically as a transitive dependency, so no action is required.

**Warning:** If you encounter issues resolving the Audience Network SDK, verify that your Gradle file is synced and try restarting Android Studio.

##### Manual installation (Not Recommended)

Download and extract the [Audience Network SDK for Android](https://developers.facebook.com/docs/audience-network/download#android). Navigate to the `AudienceNetwork/bin` folder, copy the `AudienceNetwork.aar` file, and place it in the `/libs` folder within your project. You may need to create this directory if it does not already exist. Then, add the following lines to your app's build.gradle:

```
repositories {
flatDir {
dirs 'libs'
}
}

dependencies {
...
implementation(name: 'AudienceNetwork', ext: 'aar')
}
```

**Warning:** The Audience Network SDK depends on Google Play Services (`play-services-ads-identifier` and `play-services-basement`) to retrieve the Advertising ID. Make sure your project is configured to use Google Play Services as described [here](https://developer.android.com/google/play-services/setup.html).

**Warning:** With manual installation, the AndroidX Browser dependency is not added for you. Add `implementation 'androidx.browser:browser:1.9.0'` to your app's build.gradle, otherwise Chrome Custom Tabs will not work.

## Step 3: Integration Error Mode (optional) {#error-mode}

During Audience Network SDK integration, the integration error mode setting helps you verify that your implementation is working correctly. This method gives you control over how the SDK behaves when it detects incorrect usage.

* `INTEGRATION_ERROR_CRASH_DEBUG_MODE`: The app crashes if your build has the Android [FLAG_DEBUGGABLE](https://developer.android.com/reference/android/content/pm/ApplicationInfo.html#FLAG_DEBUGGABLE) flag set. Otherwise, `INTEGRATION_ERROR_CALLBACK_MODE` is used instead (recommended during testing).
* `INTEGRATION_ERROR_CALLBACK_MODE`: The app invokes the `AdListener.onError(Ad, AdError)` callback whenever an integration error is detected.

```
// Example for setting the SDK to crash when in debug mode
AdSettings.setIntegrationErrorMode(INTEGRATION_ERROR_CRASH_DEBUG_MODE);
```

## Next Steps {#next_steps}

- Once your app has a link, you can [configure Audience Network](https://developers.facebook.com/documentation/audience-network/bidding/partner-mediation/audience-network-setup) in Monetization Manager to get ad format placement IDs.

- Follow our guides for integrating different ad formats in your app:

* [Banner and Medium Rectangle Ads](https://developers.facebook.com/documentation/audience-network/setting-up/ad-setup/android/banner)
* [Native Ads](https://developers.facebook.com/documentation/audience-network/setting-up/ad-setup/android/native)
* [Native Banner Ads](https://developers.facebook.com/documentation/audience-network/setting-up/ad-setup/android/native-banner)
* [Interstitial Ads](https://developers.facebook.com/documentation/audience-network/setting-up/ad-setup/android/interstitial)
* [Rewarded Video Ads](https://developers.facebook.com/documentation/audience-network/setting-up/ad-setup/android/rewarded-video)

*  Relevant code samples in both Swift and Objective-C are available on our [GitHub sample app respository](https://github.com/fbsamples/audience-network/tree/master/samples/android)

* [Test your ads integration](https://developers.facebook.com/documentation/audience-network/setting-up/testing) with your app.

* As soon as we receive a request for an ad from your app or website, we'll review it to make sure it complies with [Audience Network policies](https://developers.facebook.com/documentation/audience-network/optimization/best-practices/an-policy) and the [Facebook community standards](https://www.facebook.com/communitystandards)

