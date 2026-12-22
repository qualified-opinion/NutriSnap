# NutriSnap ProGuard Rules

# Firestore & Data Models (preserve field names for reflection serialization)
-keep class com.janreins.nutrisnap.data.model.** { *; }
-keep class com.janreins.nutrisnap.data.ai.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Firebase & Google Play Services
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# Jetpack Compose rules
-keep class androidx.compose.** { *; }
