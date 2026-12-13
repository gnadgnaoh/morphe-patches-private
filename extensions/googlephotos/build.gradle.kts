import com.android.build.api.dsl.ApplicationExtension

dependencies {
    // Added to the app by the shared extension.
    compileOnly(project(":extensions:shared:library"))
}

configure<ApplicationExtension> {
    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
