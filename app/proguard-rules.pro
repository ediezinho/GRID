-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keep class app.grid.car.** { *; }
# A fusão de classes cria conversões para tipos do Android 12+, e a exportação de vídeo quebra em aparelhos mais antigos.
-keep,allowshrinking,allowobfuscation class androidx.media3.** { *; }
# O login com o Google acha o provedor pelo nome da classe.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
