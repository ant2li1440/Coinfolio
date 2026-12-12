# The release build: R8 shrinks and renames the code (app/build.gradle). The libraries bring their own rules; these
# are the ones they ask the app to add.
#
# Firestore needs none: the app writes and reads its documents as maps (CloudDocuments), never as classes mapped by
# reflection. Backups and caches are org.json, by key.

# Crash reports (Crashlytics) keep file names and line numbers, and exceptions keep their names.
-keepattributes SourceFile,LineNumberTable
-keep public class * extends java.lang.Exception

# Credential Manager finds its Play services provider by name ("Sign in with Google" on developer.android.com).
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** {
  *;
}
