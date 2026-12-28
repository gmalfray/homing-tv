# Règles R8 pour la build release minifiée.

# --- kotlinx.serialization ---
# Les modèles @Serializable sont instanciés par réflexion via leur sérialiseur généré :
# on garde les sérialiseurs et les Companion pour que R8 ne les supprime pas.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

-keepclassmembers class **$$serializer { *** INSTANCE; }
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}

# Les classes de données sérialisées de l'app, gardées avec leurs champs.
-keep @kotlinx.serialization.Serializable class io.github.gmalfray.homing.** { *; }

# --- Divers ---
# Media3 (ExoPlayer), OkHttp et Coil embarquent leurs propres règles R8 ; rien à ajouter ici.
# On garde les traces de ligne pour des rapports de crash lisibles.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
