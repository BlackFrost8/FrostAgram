group = "com.frostagram"

patches {
    about {
        name = "FrostAgram"
        description = "Instagram without feed, reels, Explore or ads, and with chats you can put away."
        source = "Built on https://github.com/jean-voila/FeurStagram"
        author = "FrostAgram, on the work of the FeurStagram contributors"
        contact = "na"
        website = "na"
        license = "GPLv3"
    }
}

dependencies {
    // Provides app.morphe.util.* helpers (DOM, bytecode, references) used by the patches.
    implementation(libs.morphe.patches.library)
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xcontext-parameters")
    }
}
