import com.android.build.api.dsl.ApplicationExtension

// Left out of the extension, as other extensions add them to the app.
// Unit tests run without the app, so they need them too.
val providedByOtherExtensions = configurations.create("providedByOtherExtensions") {
    isCanBeConsumed = false
    isCanBeResolved = false
}
configurations.compileOnly { extendsFrom(providedByOtherExtensions) }
configurations.testImplementation { extendsFrom(providedByOtherExtensions) }

dependencies {
    // A program dependency, so R8 removes the annotations from the extension.
    implementation(libs.annotation)
    testImplementation(libs.junit)
    testImplementation(libs.json)

    providedByOtherExtensions(libs.morphe.extensions.library)
    providedByOtherExtensions(project(":extensions:shared:library"))
    providedByOtherExtensions(project(":extensions:shared-youtube:library"))

    compileOnly(project(":extensions:shared-youtube:stub"))
    compileOnly(project(":extensions:youtube:stub"))
}

configure<ApplicationExtension> {
    defaultConfig {
        minSdk = 26
    }

    // Logger calls android.util.Log, which throws in local unit tests unless stubbed.
    testOptions.unitTests.isReturnDefaultValues = true

    packaging {
        jniLibs {
            // Extension APKs only ship classes.dex; libass-jni is packaged separately by :patches:libassResources.
            excludes += "**/*.so"
        }
    }
}
