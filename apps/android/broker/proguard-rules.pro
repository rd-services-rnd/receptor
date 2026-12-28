# Receptor is open source and only ever debugged by its owner: keep names readable in stack traces.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# `health read` calls every record getter by reflection, so R8 must keep getters the app never calls.
-keep class androidx.health.connect.client.records.** { public *; }
-keep class androidx.health.connect.client.units.** { public *; }

# ML Kit creates its registrars by name from the manifest. Its own rule keeps the classes but not their constructors.
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

# Ktor references JVM-only debugger detection that Android doesn't have.
-dontwarn java.lang.management.**
