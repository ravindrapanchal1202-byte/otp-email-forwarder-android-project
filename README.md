# OTP Email Forwarder (Static Destination: panchal.ravindra@yahoo.com)

Native Android application that intercepts incoming OTP & bank security SMS messages and automatically emails them via TLS-encrypted SMTP to `panchal.ravindra@yahoo.com`.

## Required Android Permissions
- `android.permission.RECEIVE_SMS` — Intercept incoming OTP SMS messages
- `android.permission.INTERNET` — Connect to SMTP mail server over TLS 1.2/1.3
- `android.permission.ACCESS_NETWORK_STATE` — Check network connectivity before email dispatch
- `android.permission.READ_PHONE_STATE` — Optional, for SIM binding hash lock

## Setup Steps on Phone
1. Open the app and tap **Configure Email SMTP & App Password**.
2. Choose **Yahoo Mail** (`smtp.mail.yahoo.com:465 SSL`) or **Gmail** (`smtp.gmail.com:587 STARTTLS`).
3. Enter your sender email and generate a **Yahoo/Gmail App Password** (stored encrypted using Android Keystore).
4. Grant `RECEIVE_SMS` permission and tap **Enable OTP Email Forwarding**.
