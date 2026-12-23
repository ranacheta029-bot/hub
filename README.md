# Abdullah Mobile Hub - Android project

Ye poora Android project hai. APK aap GitHub par khud bana sakte hain (koi software install nahi karna).

## A. GitHub par APK banana (sabse aasan)
1. GitHub par NAYA PRIVATE repository banayein. Naam: abdullah-mobile-hub
2. Is folder ki SAARI files (.github folder bhi) repository mein upload karein: Add file > Upload files.
   Agar .github folder upload na ho, to Add file > Create new file mein naam `.github/workflows/build-apk.yml` likh kar file ka content paste karein.
3. Repository mein "Actions" tab kholen. "Build APK" chalne lagega (ya Run workflow dabayein). 5 se 10 minute lagte hain.
4. Run khatam hone par neeche "Artifacts" mein "Abdullah-Mobile-Hub-APK" download karein. Usme app-debug.apk hogi.
5. APK phone par install karein (Unknown apps allow karein). Purani app ke upar install hogi, data wahi rahega.
6. Agar build red (fail) ho, to Actions ke error ki last 20 lines copy karke bhejein.

## B. Android Studio mein
Android Studio kholen > Open > ye folder chunein > Build > Build APK(s).

## Zaroori note
app/keystore/hub-signing.keystore file private rakhein. Repository bhi PRIVATE rakhein.
Owner email, Google Script URL, AI key aur printer ki settings app ke andar set hoti hain, code mein nahi.
