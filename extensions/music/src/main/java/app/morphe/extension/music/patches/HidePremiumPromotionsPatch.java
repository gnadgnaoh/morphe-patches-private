package app.morphe.extension.music.patches;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.shared.Logger;

/**
 * Removes the Upgrade tab, the Music Premium offer of the account menu and the Music Premium entry of Settings
 * from the data the server sends, so the app lays its screens out as if there were no offer.
 */
@SuppressWarnings("unused")
public final class HidePremiumPromotionsPatch {
    private static final String PREMIUM_TAB_ICON = "TAB_MUSIC_PREMIUM";
    private static final int ACCOUNT_MENU_UPSELL_CASE = 104347096;

    // The patch replaces the returned values with the names of the classes and fields.
    private static String tabListClass() { return ""; }
    private static String tabListField() { return ""; }
    private static String tabClass() { return ""; }
    private static String tabIconHolderField() { return ""; }
    private static String tabIconClass() { return ""; }
    private static String tabIconField() { return ""; }
    private static String iconEnumClass() { return ""; }
    private static String iconValueField() { return ""; }
    private static String accountMenuDataClass() { return ""; }
    private static String footerField() { return ""; }
    private static String footerCaseClass() { return ""; }
    private static String footerCaseField() { return ""; }
    private static String membershipField() { return ""; }
    private static String accountMenuClass() { return ""; }
    private static String accountMenuMethod() { return ""; }
    private static String settingsHeadersClass() { return ""; }
    private static String settingsHeadersMethod() { return ""; }

    private static Tabs tabs;
    private static AccountMenu accountMenu;
    private static boolean tabsFailed;
    private static boolean accountMenuFailed;

    private static Field field(String className, String name) throws ReflectiveOperationException {
        Field field = Class.forName(className).getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static final class Tabs {
        final Field tabList;
        final Class<?> tabClass;
        final Field tabIconHolder;
        final Field tabIcon;
        final int premiumIcon;

        Tabs() throws ReflectiveOperationException {
            tabList = field(tabListClass(), tabListField());
            tabClass = Class.forName(tabClass());
            tabIconHolder = field(tabClass(), tabIconHolderField());
            tabIcon = field(tabIconClass(), tabIconField());
            Field iconValue = field(iconEnumClass(), iconValueField());
            Object premium = null;
            Object[] constants = Class.forName(iconEnumClass()).getEnumConstants();
            if (constants != null) {
                for (Object constant : constants) {
                    if (((Enum<?>) constant).name().equals(PREMIUM_TAB_ICON)) premium = constant;
                }
            }
            if (premium == null) throw new IllegalStateException("No premium tab icon");
            premiumIcon = iconValue.getInt(premium);
        }

        boolean isPremiumTab(Object tab) throws IllegalAccessException {
            if (tab == null || !tabClass.isInstance(tab)) return false;
            Object icon = tabIconHolder.get(tab);
            if (icon == null) return false;
            return tabIcon.getDeclaringClass().isInstance(icon) && tabIcon.getInt(icon) == premiumIcon;
        }
    }

    private static final class AccountMenu {
        final Class<?> dataClass;
        final Field footer;
        final Field footerCase;
        final Field membership;
        final Method toBuilder;
        final Method build;

        AccountMenu() throws ReflectiveOperationException {
            dataClass = Class.forName(accountMenuDataClass());
            footer = field(accountMenuDataClass(), footerField());
            footerCase = field(footerCaseClass(), footerCaseField());
            membership = field(accountMenuDataClass(), membershipField());
            toBuilder = dataClass.getMethod("toBuilder");
            build = toBuilder.getReturnType().getMethod("build");
        }
    }

    private static synchronized Tabs tabs() {
        if (tabs == null && !tabsFailed) {
            try {
                tabs = new Tabs();
            } catch (Exception ex) {
                tabsFailed = true;
                Logger.printException(() -> "Upgrade tab not found", ex);
            }
        }
        return tabs;
    }

    private static synchronized AccountMenu accountMenu() {
        if (accountMenu == null && !accountMenuFailed) {
            try {
                accountMenu = new AccountMenu();
            } catch (Exception ex) {
                accountMenuFailed = true;
                Logger.printException(() -> "Account menu offer not found", ex);
            }
        }
        return accountMenu;
    }

    /**
     * Injection point. Removes the Upgrade tab from the tabs of the navigation bar.
     */
    public static void filterTabs(Object result) {
        try {
            Tabs tabs = tabs();
            if (tabs == null || result == null || !tabs.tabList.getDeclaringClass().isInstance(result)) return;
            List<?> list = (List<?>) tabs.tabList.get(result);
            if (list == null) return;
            List<Object> kept = new ArrayList<>(list.size());
            for (Object tab : list) {
                if (!tabs.isPremiumTab(tab)) kept.add(tab);
            }
            if (kept.size() != list.size()) tabs.tabList.set(result, kept);
        } catch (Exception ex) {
            Logger.printException(() -> "filterTabs failure", ex);
        }
    }

    /**
     * Injection point. A copy of the account menu data without the Music Premium offer.
     */
    public static Object withoutUpsell(Object data) {
        try {
            AccountMenu menu = accountMenu();
            if (menu == null || data == null || !menu.dataClass.isInstance(data)) return data;
            Object upsell = menu.footer.get(data);
            if (upsell == null || menu.footerCase.getInt(upsell) != ACCOUNT_MENU_UPSELL_CASE) return data;
            Object copy = menu.build.invoke(menu.toBuilder.invoke(data));
            menu.footer.set(copy, null);
            menu.membership.set(copy, null);
            return copy;
        } catch (Exception ex) {
            Logger.printException(() -> "withoutUpsell failure", ex);
            return data;
        }
    }

    /**
     * Injection point. The account menu data without the Music Premium offer, while the account menu
     * or the Settings headers are being built. Elsewhere the data is returned as it is.
     */
    public static Object withoutUpsellWhileBuilding(Object data) {
        if (data == null) return null;
        try {
            for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
                String className = frame.getClassName();
                String methodName = frame.getMethodName();
                if ((className.equals(accountMenuClass()) && methodName.equals(accountMenuMethod()))
                        || (className.equals(settingsHeadersClass()) && methodName.equals(settingsHeadersMethod()))) {
                    return withoutUpsell(data);
                }
            }
        } catch (Exception ex) {
            Logger.printException(() -> "withoutUpsellWhileBuilding failure", ex);
        }
        return data;
    }
}
