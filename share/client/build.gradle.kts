plugins {
    id("emberlight.android.library")
    id("emberlight.client.isolation")
    id("emberlight.serialization")
}

dependencies {
    // Client der Gast-App (ADR 0029). Nur Plattform (HttpsURLConnection), Coroutines und JSON, kein fremder HTTP-Client.
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.kotlinx.coroutines.test)
}
