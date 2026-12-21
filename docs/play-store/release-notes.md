# Release details (Play Console → Create release)

# 1.2.0 (next update)

Contains everything in 1.1.0 below (1.1.0 was not published).

**Order:** merge to `main` first and wait for the Backend workflow to finish (migrations 0006–0007), import the new
Data safety CSV in Play Console ([data-safety.md](data-safety.md)), then roll out the app.

## Release name (≤ 50, not shown to users)
```
1.2.0 – Personal & family accounts
```
(Tag the commit `v1.2.0` so the AAB's versionName is `1.2.0`.)

## Release notes — paste exactly (each language ≤ 500 characters)
```
<bn-BD>
নতুন আপডেট ১.২.০
• নতুন: ব্যক্তিগত ও পরিবারের খাতা — আয়, খরচ, কার জন্য খরচ
• কোন দোকানে কত বাকি আর ধার দেওয়া-নেওয়ার হিসাব
• নিজের খাত যোগ করুন, মাসের রিপোর্ট ও PDF দেখুন
• এক অ্যাকাউন্টে একাধিক খাতা — দোকান ও ব্যক্তিগত আলাদা
• মাসিক বাজেট, আর ভাড়া/বিলের রিমাইন্ডার
• PIN বা আঙুলের ছাপ দিয়ে অ্যাপ লক
• দোকান: এক বিক্রিতে একাধিক পণ্য, কাস্টমারকে PDF রসিদ
• দুর্বল ইন্টারনেটে নিজে থেকে লগআউট হওয়া ঠিক হয়েছে
• Excel ফাইল, আর ব্যাকআপ ফাইল থেকে হিসাব ফেরত
</bn-BD>
<en-US>
Update 1.2.0
• New: personal and family accounts – income, spending and who it was for
• Track what you owe each shop, and money lent or borrowed
• Add your own categories; monthly report with PDF
• Several books in one account: shop and personal kept apart
• Monthly budget, and reminders for rent and bills
• Lock the app with a PIN or fingerprint
• Shops: several products in one sale, PDF receipts
• Fixed being signed out on weak internet
• Excel export, and restoring from a backup file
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
