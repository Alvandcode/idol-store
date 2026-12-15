plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.idol.store"
    compileSdk = 34

    // نسخه از تگ ریلیز تزریق می‌شود (APP_VERSION_NAME/CODE در CI)؛ پیش‌فرض برای بیلد محلی
    val appVersionName = (project.findProperty("APP_VERSION_NAME") as String?) ?: "1.0.29"
    val appVersionCode = (project.findProperty("APP_VERSION_CODE") as String?)?.toIntOrNull() ?: 10029

    defaultConfig {
        applicationId = "com.idol.store"
        minSdk = 24 // اندروید ۷ تا ۱۶ پشتیبانی می‌شود
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName

        // ⬇️ آدرس فهرست اپلیکیشن‌ها (کاتالوگ) را اینجا ست کنید.
        // یک ریپو جدا بسازید (مثلاً idol-store-catalog) و apps.json را داخلش بگذارید.
        // تا وقتی Alvandcode را عوض نکنید، اپ از کاتالوگ داخلی (assets) استفاده می‌کند.
        buildConfigField(
            "String",
            "CATALOG_URL",
            "\"https://raw.githubusercontent.com/Alvandcode/idol-store-catalog/main/apps.json\""
        )
        // ⬇️ برای ورود با کد دستگاه گیت‌هاب: یک OAuth App بساز (callback = http://localhost)
        // در github.com/settings/developers و Client ID آن را اینجا بگذار.
        // تا آن موقع، ورود با توکن شخصی (PAT) در دسترس است.
        // Public OAuth App client ID (not a client secret). Set via -PGITHUB_CLIENT_ID=... or env.
        val githubClientId = (project.findProperty("GITHUB_CLIENT_ID") as String?)
            ?: System.getenv("GITHUB_CLIENT_ID")
            ?: ""
        require(githubClientId.isBlank() || githubClientId.matches(Regex("[A-Za-z0-9._-]{1,128}"))) { "Invalid GITHUB_CLIENT_ID format" }
        buildConfigField("String", "GITHUB_CLIENT_ID", "\"$githubClientId\"")
        // ⬇️ ریپوی کاتالوگ برای پنل مدیریت (کامیت apps.json از داخل اپ)
        buildConfigField("String", "CATALOG_REPO", "\"Alvandcode/idol-store-catalog\"")
        buildConfigField("String", "CATALOG_PATH", "\"apps.json\"")
        // ⬇️ رجیستری کاربران عادی (فایل users.json در ریپوی کاتالوگ؛ توسط GitHub Action پر می‌شود)
        buildConfigField(
            "String",
            "USER_REGISTRY_URL",
            "\"https://raw.githubusercontent.com/Alvandcode/idol-store-catalog/main/users.json\""
        )
        // ⬇️ ریپوی کاتالوگ برای ساخت Issue ثبت‌نام کاربران
        buildConfigField("String", "REGISTRY_ISSUE_REPO", "\"Alvandcode/idol-store-catalog\"")
        // ⬇️ راز تولید توکن (تغییرش همه توکن‌ها را نامعتبر می‌کند؛ تو را به خودت)
        buildConfigField("String", "REG_SECRET", "\"580a81cdb31d62ab055f2982d570c499fefb6927830df851\"")
    }

    // لایسنس ثابت: هر دو بیلد debug و release با کلید ثابت (از env در CI یا فایل local) امضا
    // می‌شوند تا آپدیت‌ها بدون حذفِ نسخه قبلی، مستقیم نصب شوند.
    signingConfigs {
        create("idol") {
            val ks = System.getenv("IDOL_KEYSTORE")
                ?: rootProject.file("signing/idol-store.keystore").takeIf { it.exists() }?.absolutePath
            // پسورد: اول env (برای CI)، وگرنه مستقیم از فایل محلی signing/ (gitignore شده) —
            // تا در بیلد محلی نیازی به عبور رمز از محیط شل نباشد.
            val pass = System.getenv("IDOL_KEYSTORE_PASSWORD")
                ?: rootProject.file("signing/password.txt").takeIf { it.exists() }?.readText()?.trim()
            if (ks != null && !pass.isNullOrEmpty()) {
                storeFile = file(ks)
                storePassword = pass
                keyAlias = System.getenv("IDOL_KEY_ALIAS")
                    ?: rootProject.file("signing/alias.txt").takeIf { it.exists() }?.readText()?.trim()
                    ?: "idol-store"
                keyPassword = System.getenv("IDOL_KEY_PASSWORD") ?: pass
            }
        }
    }

    lint {
        // lintVital در ریلیز به دانلود jarهای گوگل نیاز دارد؛ در شبکه محدود ممکن نیست
        checkReleaseBuilds = false
    }

    buildTypes {
        getByName("debug") {
            if (signingConfigs.getByName("idol").storeFile != null) {
                signingConfig = signingConfigs.getByName("idol")
            }
        }
        release {
            // فشرده‌سازی R8 + حذف منابع بلااستفاده → حجم APK تقریباً نصف می‌شود
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signingConfigs.getByName("idol").storeFile != null) {
                signingConfig = signingConfigs.getByName("idol")
            }
        }
    }

    // نام فایل خروجی: idolstore-<version>.apk (مثل idolstore-1.0.10.apk)
    applicationVariants.all {
        outputs.all {
            val output = this as com.android.build.gradle.internal.api.BaseVariantOutputImpl
            output.outputFileName = "idolstore-$appVersionName.apk"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")

    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}
