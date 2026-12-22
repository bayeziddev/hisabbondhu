# Release details (Play Console → Create release)

# 1.2.0 (next update)

Contains everything in 1.1.0 below (1.1.0 was not published).

**Order:** merge to `main` first and wait for the Backend workflow to finish (migration 0009; 0006–0008 are already there), import the new
Data safety CSV in Play Console ([data-safety.md](data-safety.md)), then roll out the app.

## Release name (≤ 50, not shown to users)
```
1.2.0 – Mess, personal & family accounts
```
(Tag the commit `v1.2.0` so the AAB's versionName is `1.2.0`.)

## Release notes — paste exactly (each language ≤ 500 characters)
```
<bn-BD>
নতুন আপডেট ১.২.০
• নতুন: মেসের হিসাব — মিল, বাজার, জমা, মিল রেট, কে কত দেবে; সদস্যরা নিজের ফোনেই দেখবেন
• নতুন: ব্যক্তিগত ও পরিবারের আয়-খরচ, দোকানের বাকি, ধার
• কাস্টমার নিজের ফোনেই দোকানের বাকির হিসাব দেখবেন
• এক অ্যাকাউন্টে একাধিক খাতা
• মাসিক বাজেট, ভাড়া/বিলের রিমাইন্ডার, মাসের PDF রিপোর্ট
• PIN বা আঙুলের ছাপ দিয়ে লক, হোম স্ক্রিন উইজেট, ট্যাবলেট লেআউট
• দোকান: এক বিক্রিতে একাধিক পণ্য, PDF রসিদ
• Excel ফাইল, ব্যাকআপ থেকে হিসাব ফেরত
• দুর্বল নেটে লগআউট ও ভাষা বাছাই ঠিক হয়েছে
</bn-BD>
<en-US>
Update 1.2.0
• New: mess accounts – meals, bazar, deposits, meal rate, who owes what; members see it on their phones
• New: personal and family income, spending, dues, loans
• Customers can see their shop dues on their own phone
• Several books in one account
• Budget, rent/bill reminders, monthly PDF
• PIN/fingerprint lock, widget, tablet layout
• Shops: several products in one sale, PDF receipts
• Excel export, restore from backup
• Fixed: sign-outs on weak internet, language choice
</en-US>
```

---

# 1.1.0 (not published; included in 1.2.0)

**Order:** merge to `main` first and wait for the Backend workflow to finish (migrations 0004–0005), then roll out the app.

## Release name (≤ 50, not shown to users)
```
1.1.0 – Multi-product sale, receipt, fixes
```
(Tag the commit `v1.1.0` so the AAB's versionName is `1.1.0`.)

## Release notes — paste exactly (each language ≤ 500 characters)
```
<bn-BD>
নতুন আপডেট ১.১.০
• এক বিক্রিতে একাধিক পণ্য লিখুন
• কাস্টমারকে রসিদ (ক্যাশ মেমো) PDF পাঠান
• দুর্বল ইন্টারনেটে নিজে থেকে লগআউট হওয়ার সমস্যা ঠিক হয়েছে
• ব্যাকআপ আরও নির্ভরযোগ্য
• বাকির রিমাইন্ডার এখন সকালে আসে
• আরও ছোট ছোট সমস্যার সমাধান
</bn-BD>
<en-US>
Update 1.1.0
• Add several products to one sale
• Send customers a receipt (cash memo) as PDF
• Fixed being signed out on weak internet
• More reliable backup
• Due reminders now arrive in the morning
• Other small fixes
</en-US>
```

---

# 1.0.0 (live)

## Release name (≤ 50, not shown to users)
```
1.0.0 – First release
```
(Tag the commit `v1.0.0` so the AAB's versionName is `1.0.0`. The versionCode is set automatically by CI.)

## Release notes — paste exactly (each language ≤ 500 characters)
```
<bn-BD>
হিসাববন্ধু-র প্রথম সংস্করণ!
• ইন্টারনেট ছাড়াই বিক্রি, বাকি, খরচ ও কেনার হিসাব
• কাস্টমার ও সাপ্লায়ারের বাকির খাতা, রিমাইন্ডার
• WhatsApp/SMS-এ বাংলা মেসেজ ও PDF হিসাব বিবরণী
• স্টক, কম স্টকের সতর্কতা ও রিপোর্ট
• ইমেইল কোড দিয়ে নিরাপদ অ্যাকাউন্ট ও নিজে থেকে ব্যাকআপ
</bn-BD>
<en-US>
The first release of HisabBondhu!
• Record sales, dues, expenses and purchases without internet
• Customer & supplier credit ledger with reminders
• Bangla WhatsApp/SMS messages and PDF statements
• Stock tracking, low-stock alerts and reports
• Secure account with email code sign-in and automatic backup
</en-US>
```
If Play only shows the `<en-US>` box, add Bengali as a store language first (Store presence → Store listings → Manage translations), or paste only the `<en-US>` block.
