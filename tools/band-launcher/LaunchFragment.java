/*
 * Otvorí skrytú stránku "Third App Support" (ThirdAppDebugFragment) v medzinárodnej Mi Fitness.
 * Spúšťa sa cez `app_process` ako shell používateľ – pozri tools/deploy-band.ps1.
 *
 * Prevzaté z https://github.com/oryonatan/xiaomi-band-development (MIT, scripts/deploy.sh).
 * Mená tried FragmentParams$b / metód e(), b() sú obfuskované a platia pre verziu Mi Fitness,
 * na ktorej to autor overil – pri inej verzii sa môžu líšiť (chyba NoSuchMethodException).
 */
import android.content.Intent;
import android.os.Looper;
import android.os.Parcelable;

public class LaunchFragment {
    public static void main(String[] args) {
        try {
            Looper.prepareMainLooper();
            String apkPath = args[0];
            dalvik.system.PathClassLoader cl =
                new dalvik.system.PathClassLoader(apkPath, ClassLoader.getSystemClassLoader());
            Class<?> builderClass = cl.loadClass("com.xiaomi.fitness.baseui.common.FragmentParams$b");
            Object builder = builderClass.newInstance();
            Class<?> fragmentClass = cl.loadClass("com.xiaomi.xms.wearable.ui.debug.ThirdAppDebugFragment");
            builderClass.getMethod("e", Class.class).invoke(builder, fragmentClass);
            Object fp = builderClass.getMethod("b").invoke(builder);

            Intent intent = new Intent();
            intent.setClassName("com.xiaomi.wearable", "com.xiaomi.fitness.baseui.common.CommonBaseActivity");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.putExtra("fragment_param", (Parcelable) fp);

            java.lang.reflect.Method getService = Class.forName("android.app.ActivityManager").getDeclaredMethod("getService");
            getService.setAccessible(true);
            Object am = getService.invoke(null);
            for (java.lang.reflect.Method m : am.getClass().getMethods()) {
                if (m.getName().equals("startActivity") && m.getParameterTypes().length == 10) {
                    Object[] a = new Object[10];
                    Class<?>[] p = m.getParameterTypes();
                    for (int i = 0; i < 10; i++) {
                        if (p[i] == int.class) a[i] = 0;
                        else if (p[i] == Intent.class) a[i] = intent;
                        else if (p[i] == String.class && i == 1) a[i] = "com.android.shell";
                        else a[i] = null;
                    }
                    m.invoke(am, a);
                    System.out.println("SUCCESS");
                    return;
                }
            }
            System.out.println("FAILED: no matching startActivity method");
        } catch (Throwable e) {
            System.err.println("ERROR: " + e);
            e.printStackTrace();
        }
    }
}
