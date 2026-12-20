/*
 * Otvorí skrytú stránku "Third App Support" (ThirdAppDebugFragment) v medzinárodnej Mi Fitness.
 * Spúšťa sa cez `app_process` ako shell používateľ – pozri tools/deploy-band.ps1.
 *
 * Prevzaté z https://github.com/oryonatan/xiaomi-band-development (MIT, scripts/deploy.sh).
 * Mená tried FragmentParams$b / metód e(), b() sú obfuskované a platia pre verziu Mi Fitness,
 * na ktorej to autor overil – pri inej verzii sa môžu líšiť (chyba NoSuchMethodException).
 *
 * Použitie (app_process):
 *   LaunchFragment <apk[:split...]> [fragmentClass] [builderClass] [setClassMethod] [buildMethod] [hostActivity]
 *   LaunchFragment --find <apk[:split...]>   vypíše kandidátske triedy (keď sa mená v novej verzii zmenia)
 */
import android.content.Intent;
import android.os.Looper;
import android.os.Parcelable;
import java.lang.reflect.Method;
import java.util.Enumeration;

public class LaunchFragment {
    public static void main(String[] args) {
        if (args.length >= 2 && args[0].equals("--find")) { find(args[1]); return; }
        String step = "start";
        try {
            Looper.prepareMainLooper();
            String apkPath = args[0];
            String fragmentName = arg(args, 1, "com.xiaomi.xms.wearable.ui.debug.ThirdAppDebugFragment");
            String builderName = arg(args, 2, "com.xiaomi.fitness.baseui.common.FragmentParams$b");
            String setName = arg(args, 3, "e");
            String buildName = arg(args, 4, "b");
            String hostActivity = arg(args, 5, "com.xiaomi.fitness.baseui.common.CommonBaseActivity");
            dalvik.system.PathClassLoader cl =
                new dalvik.system.PathClassLoader(apkPath, ClassLoader.getSystemClassLoader());
            step = "exported?";
            printActivityInfo(hostActivity);
            step = "load builder " + builderName;
            Class<?> builderClass = cl.loadClass(builderName);
            Object builder = builderClass.newInstance();
            step = "load fragment " + fragmentName;
            Class<?> fragmentClass = cl.loadClass(fragmentName);
            step = "builder." + setName + "(Class)";
            builderClass.getMethod(setName, Class.class).invoke(builder, fragmentClass);
            step = "builder." + buildName + "()";
            Object fp = builderClass.getMethod(buildName).invoke(builder);

            Intent intent = new Intent();
            intent.setClassName("com.xiaomi.wearable", hostActivity);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.putExtra("fragment_param", (Parcelable) fp);

            step = "startActivity " + hostActivity;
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
            Throwable root = e;
            while (root.getCause() != null) root = root.getCause();
            // všetko na stdout, nech to PowerShell zachytí v poradí
            System.out.println("ERROR at [" + step + "]: " + root);
            root.printStackTrace(System.out);
        }
    }

    private static String arg(String[] a, int i, String def) {
        return a.length > i && !a[i].isEmpty() ? a[i] : def;
    }

    /** Prehľadá dex súbory Mi Fitness a vypíše triedy, ktoré môžu byť debug stránkou / builderom. */
    @SuppressWarnings("deprecation")
    private static void find(String apks) {
        java.util.regex.Pattern pat = java.util.regex.Pattern.compile(
            "(?i).*(thirdapp|third_app|appdebug|\\.debug\\..*fragment|fragmentparams|commonbaseactivity).*");
        for (String apk : apks.split(":")) {
            try {
                dalvik.system.DexFile df = new dalvik.system.DexFile(apk);
                for (Enumeration<String> e = df.entries(); e.hasMoreElements(); ) {
                    String n = e.nextElement();
                    if (pat.matcher(n).matches()) System.out.println("CLASS " + n);
                }
            } catch (Throwable t) { System.out.println("SKIP " + apk + " " + t); }
        }
        try {
            ClassLoader cl = new dalvik.system.PathClassLoader(apks, ClassLoader.getSystemClassLoader());
            Class<?> b = cl.loadClass("com.xiaomi.fitness.baseui.common.FragmentParams$b");
            for (Method m : b.getDeclaredMethods()) System.out.println("BUILDER " + m);
        } catch (Throwable t) { System.out.println("BUILDER ? " + t); }
    }

    /** Je aktivita exportovaná? Shell (uid 2000) smie spustiť len exportované aktivity. */
    private static void printActivityInfo(String activity) {
        try {
            Object pm = Class.forName("android.app.AppGlobals").getMethod("getPackageManager").invoke(null);
            android.content.ComponentName cn = new android.content.ComponentName("com.xiaomi.wearable", activity);
            Object info = null;
            for (Method m : pm.getClass().getMethods()) {
                if (!m.getName().equals("getActivityInfo") || m.getParameterTypes().length != 3) continue;
                Class<?> f = m.getParameterTypes()[1];
                info = m.invoke(pm, cn, f == long.class ? (Object) 0L : (Object) 0, 0);
                break;
            }
            if (info == null) { System.out.println("ACTIVITY " + activity + " NOT FOUND"); return; }
            boolean exported = info.getClass().getField("exported").getBoolean(info);
            Object perm = info.getClass().getField("permission").get(info);
            System.out.println("ACTIVITY " + activity + " exported=" + exported + " permission=" + perm);
        } catch (Throwable t) {
            Throwable r = t; while (r.getCause() != null) r = r.getCause();
            System.out.println("ACTIVITY " + activity + " info? " + r);
        }
    }
}
