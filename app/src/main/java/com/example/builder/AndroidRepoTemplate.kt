package com.example.builder

enum class BuilderCodeMode(val label: String) {
    WEB_APP("Web App → APK"),
    COMPOSE_KOTLIN("Compose → APK")
}

data class RepoTemplateFile(
    val path: String,
    val content: String
)

object AndroidRepoTemplate {

    fun sanitizeSlug(appName: String): String {
        val cleaned = appName.lowercase()
            .replace(Regex("[^a-z0-9]"), "")
            .take(18)
        return if (cleaned.length >= 2) cleaned else "myapp"
    }

    fun sanitizeAppLabel(appName: String): String {
        val cleaned = appName.trim()
            .replace("\"", "")
            .replace("<", "")
            .replace(">", "")
            .replace("&", "and")
            .take(30)
        return cleaned.ifBlank { "My App" }
    }

    fun extractHtmlCode(rawResponse: String): String {
        val fenceRegex = Regex("```(?:html)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
        val match = fenceRegex.find(rawResponse)
        val candidate = (match?.groupValues?.getOrNull(1) ?: rawResponse).trim()
        return if (candidate.contains("<html", ignoreCase = true) ||
            candidate.contains("<!doctype", ignoreCase = true)
        ) {
            candidate
        } else {
            """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>App</title>
            </head>
            <body>
            $candidate
            </body>
            </html>
            """.trimIndent()
        }
    }

    fun extractKotlinCode(rawResponse: String): String {
        val fenceRegex = Regex("```(?:kotlin|kt)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
        val match = fenceRegex.find(rawResponse)
        return (match?.groupValues?.getOrNull(1) ?: rawResponse).trim()
    }

    fun buildProjectFiles(
        appName: String,
        mode: BuilderCodeMode,
        code: String
    ): List<RepoTemplateFile> {
        val label = sanitizeAppLabel(appName)
        val slug = sanitizeSlug(label)
        val appId = "com.generated.app.$slug"

        val gradleProps = """
            org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
            android.useAndroidX=true
            android.nonTransitiveRClass=true
        """.trimIndent()

        val settingsGradle = """
            pluginManagement {
                repositories {
                    google()
                    mavenCentral()
                    gradlePluginPortal()
                }
            }
            dependencyResolutionManagement {
                repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                repositories {
                    google()
                    mavenCentral()
                }
            }
            rootProject.name = "$label"
            include(":app")
        """.trimIndent()

        val stringsXml = """
            <resources>
                <string name="app_name">$label</string>
            </resources>
        """.trimIndent()

        val workflowYaml = """
            name: Build APK

            on:
              push:
                branches: [ main, master ]
              workflow_dispatch:

            permissions:
              contents: write

            jobs:
              build:
                runs-on: ubuntu-latest
                steps:
                  - uses: actions/checkout@v4
                  - uses: actions/setup-java@v4
                    with:
                      distribution: temurin
                      java-version: '17'
                  - uses: gradle/actions/setup-gradle@v4
                    with:
                      gradle-version: '8.11.1'
                  - name: Build Debug APK
                    run: gradle assembleDebug --no-daemon
                  - name: Copy APK
                    run: cp app/build/outputs/apk/debug/app-debug.apk $slug.apk
                  - name: Release APK
                    uses: softprops/action-gh-release@v2
                    with:
                      tag_name: v1.0.${'$'}{{ github.run_number }}
                      name: $label v1.0.${'$'}{{ github.run_number }}
                      files: $slug.apk
        """.trimIndent()

        return if (mode == BuilderCodeMode.WEB_APP) {
            val rootBuild = """
                plugins {
                    id("com.android.application") version "8.7.3" apply false
                }
            """.trimIndent()

            val appBuild = """
                plugins {
                    id("com.android.application")
                }

                android {
                    namespace = "com.generated.app"
                    compileSdk = 35

                    defaultConfig {
                        applicationId = "$appId"
                        minSdk = 24
                        targetSdk = 35
                        versionCode = 1
                        versionName = "1.0"
                    }

                    buildTypes {
                        release {
                            isMinifyEnabled = false
                        }
                    }

                    compileOptions {
                        sourceCompatibility = JavaVersion.VERSION_17
                        targetCompatibility = JavaVersion.VERSION_17
                    }
                }
            """.trimIndent()

            val manifest = """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                    <uses-permission android:name="android.permission.INTERNET" />
                    <application
                        android:allowBackup="true"
                        android:label="@string/app_name"
                        android:theme="@android:style/Theme.Material.Light.NoActionBar">
                        <activity
                            android:name=".MainActivity"
                            android:exported="true"
                            android:configChanges="orientation|screenSize|keyboardHidden">
                            <intent-filter>
                                <action android:name="android.intent.action.MAIN" />
                                <category android:name="android.intent.category.LAUNCHER" />
                            </intent-filter>
                        </activity>
                    </application>
                </manifest>
            """.trimIndent()

            val mainActivityJava = """
                package com.generated.app;

                import android.annotation.SuppressLint;
                import android.app.Activity;
                import android.os.Bundle;
                import android.webkit.WebChromeClient;
                import android.webkit.WebSettings;
                import android.webkit.WebView;
                import android.webkit.WebViewClient;

                public class MainActivity extends Activity {
                    private WebView webView;

                    @SuppressLint("SetJavaScriptEnabled")
                    @Override
                    protected void onCreate(Bundle savedInstanceState) {
                        super.onCreate(savedInstanceState);
                        webView = new WebView(this);
                        WebSettings settings = webView.getSettings();
                        settings.setJavaScriptEnabled(true);
                        settings.setDomStorageEnabled(true);
                        settings.setDatabaseEnabled(true);
                        settings.setLoadWithOverviewMode(true);
                        settings.setUseWideViewPort(true);
                        webView.setWebViewClient(new WebViewClient());
                        webView.setWebChromeClient(new WebChromeClient());
                        webView.loadUrl("file:///android_asset/index.html");
                        setContentView(webView);
                    }

                    @Override
                    public void onBackPressed() {
                        if (webView != null && webView.canGoBack()) {
                            webView.goBack();
                        } else {
                            super.onBackPressed();
                        }
                    }
                }
            """.trimIndent()

            // IMPORTANT: workflow YAML is placed LAST so only the final push triggers Actions!
            listOf(
                RepoTemplateFile("gradle.properties", gradleProps),
                RepoTemplateFile("settings.gradle.kts", settingsGradle),
                RepoTemplateFile("build.gradle.kts", rootBuild),
                RepoTemplateFile("app/build.gradle.kts", appBuild),
                RepoTemplateFile("app/src/main/AndroidManifest.xml", manifest),
                RepoTemplateFile("app/src/main/res/values/strings.xml", stringsXml),
                RepoTemplateFile("app/src/main/java/com/generated/app/MainActivity.java", mainActivityJava),
                RepoTemplateFile("app/src/main/assets/index.html", extractHtmlCode(code)),
                RepoTemplateFile(".github/workflows/build-apk.yml", workflowYaml)
            )
        } else {
            val rootBuild = """
                plugins {
                    id("com.android.application") version "8.7.3" apply false
                    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
                    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
                }
            """.trimIndent()

            val appBuild = """
                plugins {
                    id("com.android.application")
                    id("org.jetbrains.kotlin.android")
                    id("org.jetbrains.kotlin.plugin.compose")
                }

                android {
                    namespace = "com.generated.app"
                    compileSdk = 35

                    defaultConfig {
                        applicationId = "$appId"
                        minSdk = 24
                        targetSdk = 35
                        versionCode = 1
                        versionName = "1.0"
                    }

                    compileOptions {
                        sourceCompatibility = JavaVersion.VERSION_17
                        targetCompatibility = JavaVersion.VERSION_17
                    }

                    kotlinOptions {
                        jvmTarget = "17"
                    }

                    buildFeatures {
                        compose = true
                    }
                }

                dependencies {
                    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
                    implementation("androidx.activity:activity-compose:1.9.3")
                    implementation("androidx.compose.ui:ui")
                    implementation("androidx.compose.material3:material3")
                    implementation("androidx.compose.material:material-icons-core")
                }
            """.trimIndent()

            val manifest = """
                <?xml version="1.0" encoding="utf-8"?>
                <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                    <uses-permission android:name="android.permission.INTERNET" />
                    <application
                        android:allowBackup="true"
                        android:label="@string/app_name"
                        android:theme="@android:style/Theme.Material.Light.NoActionBar">
                        <activity
                            android:name=".MainActivity"
                            android:exported="true">
                            <intent-filter>
                                <action android:name="android.intent.action.MAIN" />
                                <category android:name="android.intent.category.LAUNCHER" />
                            </intent-filter>
                        </activity>
                    </application>
                </manifest>
            """.trimIndent()

            val kotlinCode = ensurePackageName(extractKotlinCode(code))

            listOf(
                RepoTemplateFile("gradle.properties", gradleProps),
                RepoTemplateFile("settings.gradle.kts", settingsGradle),
                RepoTemplateFile("build.gradle.kts", rootBuild),
                RepoTemplateFile("app/build.gradle.kts", appBuild),
                RepoTemplateFile("app/src/main/AndroidManifest.xml", manifest),
                RepoTemplateFile("app/src/main/res/values/strings.xml", stringsXml),
                RepoTemplateFile("app/src/main/java/com/generated/app/MainActivity.kt", kotlinCode),
                RepoTemplateFile(".github/workflows/build-apk.yml", workflowYaml)
            )
        }
    }

    private fun ensurePackageName(kotlinSource: String): String {
        val trimmed = kotlinSource.trim()
        return if (trimmed.startsWith("package ")) {
            trimmed.replaceFirst(Regex("^package\\s+[^\\r\\n]+"), "package com.generated.app")
        } else {
            "package com.generated.app\n\n$trimmed"
        }
    }
}
