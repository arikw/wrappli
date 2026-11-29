# R8 may shrink ARSCLib, apksig and BouncyCastle: they are called directly, not by reflection.
# (BouncyCastle is used only to build the self-signed certificate; the JCA providers in use are
# Android's own.) Checked by the release smoke test in docs/RELEASING.md.
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
-dontwarn java.awt.**
-dontwarn javax.swing.**
