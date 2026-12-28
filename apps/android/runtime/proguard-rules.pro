# Receptor is open source and only ever debugged by its owner: keep names readable in stack traces.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# Ktor references JVM-only debugger detection that Android doesn't have.
-dontwarn java.lang.management.**
