package com.example.ielts.utils

object Constants {
    // Backend trên Render, dùng cho bản nộp và điện thoại thật.
    // Khi chạy backend trên máy tính (PORT=8787) với máy ảo, tạm đổi thành "http://10.0.2.2:8787/" và đừng commit.
    const val BASE_URL = "https://nt118-r14-group20.onrender.com/"

    // SharedPreferences keys
    const val PREF_NAME = "ielts_user_prefs"
    const val KEY_AUTH_TOKEN = "auth_token"
    const val KEY_REFRESH_TOKEN = "refresh_token"
    const val KEY_TARGET_BAND = "target_band"
    const val KEY_IS_LOGGED_IN = "is_logged_in"
    const val KEY_USER_NAME = "user_name"
    const val KEY_USER_EMAIL = "user_email"

    // Cloudinary (unsigned upload) - avatar
    const val CLOUDINARY_CLOUD_NAME = "fdawugjr"
    const val CLOUDINARY_AVATAR_PRESET = "bandup_avatar"

    // Mã Web Client ID từ Google Cloud Console
    const val GOOGLE_WEB_CLIENT_ID = "196474169898-qfrti0ejk2e5fmkn5bkbjmbi3a3c0138.apps.googleusercontent.com"
}
