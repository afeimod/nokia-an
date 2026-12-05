package com.nokia.ultra;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.telephony.AccessNetworkConstants;
import android.telephony.CellSignalStrength;
import android.telephony.CellSignalStrengthCdma;
import android.telephony.CellSignalStrengthGsm;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import android.telephony.CellSignalStrengthTdscdma;
import android.telephony.CellSignalStrengthWcdma;
import android.telephony.NetworkRegistrationInfo;
import android.telephony.PhoneStateListener;
import android.telephony.ServiceState;
import android.telephony.SignalStrength;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;
import androidx.annotation.RequiresApi;
import androidx.core.content.ContextCompat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;

/** Lifecycle-bound, best-effort snapshots and callbacks for each active cellular subscription. */
public final class CellularStatus {
  private static final long REFRESH_INTERVAL_MS = 5_000L;
  private static final int SERVICE_UNKNOWN = -1;
  private static final int FALLBACK_BINDING_KEY = Integer.MIN_VALUE;

  private final Context context;
  private final Runnable onChanged;
  private final Handler mainHandler = new Handler(Looper.getMainLooper());
  private final Map<Integer, SubscriptionBinding> bindings = new LinkedHashMap<>();
  private final Runnable refreshRunnable =
      new Runnable() {
        @Override
        public void run() {
          if (!started) return;
          refreshFromDevice(false);
          mainHandler.postDelayed(this, REFRESH_INTERVAL_MS);
        }
      };
  private final BroadcastReceiver stateReceiver =
      new BroadcastReceiver() {
        @Override
        public void onReceive(Context ignored, Intent intent) {
          if (started) refreshFromDevice(false);
        }
      };

  private volatile String operator = "未知运营商";
  private volatile int level = -1;
  private volatile String summary = "网络状态未知";
  private volatile List<SimStatus> currentSnapshots = Collections.emptyList();
  private boolean started;
  private Boolean lastPhoneStatePermission;
  private boolean receiverRegistered;
  private boolean subscriptionsListenerRegistered;
  private SubscriptionManager subscriptionManager;
  private SubscriptionManager.OnSubscriptionsChangedListener subscriptionsChangedListener;

  public CellularStatus(Context context, Runnable onChanged) {
    Objects.requireNonNull(context, "context");
    Context appContext = context.getApplicationContext();
    this.context = appContext != null ? appContext : context;
    this.onChanged = Objects.requireNonNull(onChanged, "onChanged");
    subscriptionManager =
        (SubscriptionManager) this.context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
  }

  /** Begin observing while the owning UI is in the foreground. Safe to call more than once. */
  public void start() {
    if (Looper.myLooper() != Looper.getMainLooper()) {
      mainHandler.post(this::start);
      return;
    }
    if (started) return;
    started = true;
    registerStateReceiver();
    registerSubscriptionsChangedListener();
    refreshFromDevice(true);
    mainHandler.removeCallbacks(refreshRunnable);
    mainHandler.postDelayed(refreshRunnable, REFRESH_INTERVAL_MS);
  }

  /** Stop all per-subscription callbacks, listeners, broadcasts, and polling. */
  public void stop() {
    if (Looper.myLooper() != Looper.getMainLooper()) {
      mainHandler.post(this::stop);
      return;
    }
    if (!started) return;
    started = false;
    mainHandler.removeCallbacks(refreshRunnable);
    unregisterStateReceiver();
    unregisterSubscriptionsChangedListener();
    for (SubscriptionBinding binding : new ArrayList<>(bindings.values())) {
      unregisterTelephonyListeners(binding);
    }
    bindings.clear();
    lastPhoneStatePermission = null;
  }

  /** True when the app must ask the user for READ_PHONE_STATE to enumerate all active SIMs. */
  public boolean permissionNeeded() {
    return !hasReadPhoneState();
  }

  /**
   * SIM/network operator for the default-data subscription, then voice default, then first card.
   */
  public String operator() {
    return operator;
  }

  /** Signal level in [0, 4] for the selected default subscription, or -1 if unavailable. */
  public int level() {
    return level;
  }

  /** Human-readable summary for the default-data subscription, or an honest empty-state label. */
  public String summary() {
    return summary;
  }

  /** Immutable, slot-ordered snapshots. Equal carrier names on different SIMs are preserved. */
  public List<SimStatus> snapshots() {
    return currentSnapshots;
  }

  /** Alias for UI code that treats the snapshots as per-card rows. */
  public List<SimStatus> cards() {
    return snapshots();
  }

  /** Text suitable for displaying both cards; each slot is emitted independently. */
  public String cardsSummary() {
    return formatCardsSummary(currentSnapshots);
  }

  /** Conservative normalized carriers whose MCC/MNC assignment is explicitly recognized. */
  public enum CarrierKey {
    UNKNOWN,
    CHINA_MOBILE,
    CHINA_UNICOM,
    CHINA_TELECOM,
    CHINA_BROADNET
  }

  /** Immutable public snapshot for one active subscription. Slot indices are zero-based. */
  public static final class SimStatus {
    public final int subscriptionId;
    public final int slotIndex;

    /** Human-facing slot number, e.g. SIM1; uses 默认卡 when the slot is unavailable. */
    public final String slotLabel;

    public final String label;
    public final String operator;
    public final CarrierKey carrierKey;
    public final int level;
    public final boolean defaultData;
    public final boolean registered;
    public final boolean emergencyOnly;
    public final int serviceState;
    public final String summary;

    SimStatus(
        int subscriptionId,
        int slotIndex,
        String label,
        String operator,
        int level,
        boolean defaultData,
        boolean registered,
        boolean emergencyOnly,
        int serviceState,
        String summary) {
      this(
          subscriptionId,
          slotIndex,
          label,
          operator,
          CarrierKey.UNKNOWN,
          level,
          defaultData,
          registered,
          emergencyOnly,
          serviceState,
          summary);
    }

    SimStatus(
        int subscriptionId,
        int slotIndex,
        String label,
        String operator,
        CarrierKey carrierKey,
        int level,
        boolean defaultData,
        boolean registered,
        boolean emergencyOnly,
        int serviceState,
        String summary) {
      this.subscriptionId = subscriptionId;
      this.slotIndex = slotIndex;
      this.slotLabel = slotIndex < 0 ? "默认卡" : "SIM" + (slotIndex + 1);
      this.label = clean(label).isEmpty() ? "SIM" : clean(label);
      this.operator = clean(operator).isEmpty() ? "未知运营商" : clean(operator);
      this.carrierKey = carrierKey == null ? CarrierKey.UNKNOWN : carrierKey;
      this.level = normalizeLevel(level);
      this.defaultData = defaultData;
      this.registered = registered;
      this.emergencyOnly = emergencyOnly;
      this.serviceState = serviceState;
      this.summary = clean(summary);
    }

    @Override
    public boolean equals(Object other) {
      if (this == other) return true;
      if (!(other instanceof SimStatus)) return false;
      SimStatus that = (SimStatus) other;
      return subscriptionId == that.subscriptionId
          && slotIndex == that.slotIndex
          && level == that.level
          && defaultData == that.defaultData
          && registered == that.registered
          && emergencyOnly == that.emergencyOnly
          && serviceState == that.serviceState
          && label.equals(that.label)
          && slotLabel.equals(that.slotLabel)
          && operator.equals(that.operator)
          && carrierKey == that.carrierKey
          && summary.equals(that.summary);
    }

    @Override
    public int hashCode() {
      return Objects.hash(
          subscriptionId,
          slotIndex,
          slotLabel,
          label,
          operator,
          carrierKey,
          level,
          defaultData,
          registered,
          emergencyOnly,
          serviceState,
          summary);
    }
  }

  private void registerStateReceiver() {
    IntentFilter filter = new IntentFilter();
    filter.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
    filter.addAction("android.intent.action.SIM_STATE_CHANGED");
    filter.addAction("android.telephony.action.DEFAULT_SUBSCRIPTION_CHANGED");
    filter.addAction("android.telephony.action.DEFAULT_DATA_SUBSCRIPTION_CHANGED");
    try {
      // Telephony state broadcasts can be sent by privileged system components. Export only this
      // narrow, read-only receiver; receiving one merely triggers a fresh local snapshot.
      ContextCompat.registerReceiver(
          context, stateReceiver, filter, ContextCompat.RECEIVER_EXPORTED);
      receiverRegistered = true;
    } catch (RuntimeException ignored) {
      // Subscription callbacks and periodic polling remain active if registration is rejected.
    }
  }

  private void unregisterStateReceiver() {
    if (!receiverRegistered) return;
    try {
      context.unregisterReceiver(stateReceiver);
    } catch (RuntimeException ignored) {
      // Already unregistered by the platform or an unusual Context implementation.
    }
    receiverRegistered = false;
  }

  @SuppressWarnings("deprecation")
  private void registerSubscriptionsChangedListener() {
    if (subscriptionManager == null || subscriptionsListenerRegistered) return;
    subscriptionsChangedListener =
        new SubscriptionManager.OnSubscriptionsChangedListener() {
          @Override
          public void onSubscriptionsChanged() {
            mainHandler.post(
                () -> {
                  if (started) refreshFromDevice(false);
                });
          }
        };
    try {
      if (Build.VERSION.SDK_INT >= 30) {
        subscriptionManager.addOnSubscriptionsChangedListener(
            command -> mainHandler.post(command), subscriptionsChangedListener);
      } else {
        subscriptionManager.addOnSubscriptionsChangedListener(subscriptionsChangedListener);
      }
      subscriptionsListenerRegistered = true;
    } catch (RuntimeException ignored) {
      subscriptionsChangedListener = null;
    }
  }

  @SuppressWarnings("deprecation")
  private void unregisterSubscriptionsChangedListener() {
    if (!subscriptionsListenerRegistered || subscriptionManager == null) return;
    try {
      subscriptionManager.removeOnSubscriptionsChangedListener(subscriptionsChangedListener);
    } catch (RuntimeException ignored) {
      // Listener removal is best-effort; it checks started before touching state.
    }
    subscriptionsListenerRegistered = false;
    subscriptionsChangedListener = null;
  }

  private void refreshFromDevice(boolean notifyInitially) {
    if (!started) return;
    boolean permission = hasReadPhoneState();
    if (lastPhoneStatePermission != null && lastPhoneStatePermission != permission) {
      // Permission can change in Settings without an Activity permission-result callback. Drop
      // cached observations and recreate registrations rather than retaining revoked/stale data.
      for (SubscriptionBinding binding : new ArrayList<>(bindings.values())) {
        unregisterTelephonyListeners(binding);
      }
      bindings.clear();
    }
    lastPhoneStatePermission = permission;

    int defaultDataSubscriptionId = resolveDefaultDataSubscriptionId();
    int preferredSubscriptionId =
        defaultDataSubscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID
            ? defaultDataSubscriptionId
            : resolveDefaultSubscriptionId();
    List<SubscriptionInfo> activeSubscriptions = readActiveSubscriptions();
    boolean enumerateAll = activeSubscriptions != null;
    List<SubscriptionInfo> validSubscriptions = new ArrayList<>();
    if (enumerateAll) {
      for (SubscriptionInfo info : activeSubscriptions) {
        if (info != null) validSubscriptions.add(info);
      }
    }
    Map<Integer, SubscriptionInfo> desired = new LinkedHashMap<>();
    if (enumerateAll) {
      Collections.sort(
          validSubscriptions,
          (first, second) -> {
            int slotOrder = Integer.compare(first.getSimSlotIndex(), second.getSimSlotIndex());
            return slotOrder != 0
                ? slotOrder
                : Integer.compare(first.getSubscriptionId(), second.getSubscriptionId());
          });
      for (SubscriptionInfo info : validSubscriptions) {
        desired.put(info.getSubscriptionId(), info);
      }
    } else {
      // Without READ_PHONE_STATE (or when list access is rejected), observe only the platform's
      // default subscription. Never claim this limited result represents both SIMs.
      desired.put(fallbackBindingKey(preferredSubscriptionId), null);
    }
    reconcileBindings(desired);

    boolean airplaneMode = isAirplaneModeOn();
    List<SimStatus> nextSnapshots = new ArrayList<>();
    for (Map.Entry<Integer, SubscriptionInfo> entry : desired.entrySet()) {
      SubscriptionBinding binding = bindings.get(entry.getKey());
      if (binding == null) continue;
      SimStatus status =
          readStatus(binding, entry.getValue(), defaultDataSubscriptionId, airplaneMode);
      // The permission-limited fallback is not an active card if the default phone reports no SIM.
      if (entry.getValue() == null
          && readSimState(binding.manager) == TelephonyManager.SIM_STATE_ABSENT) {
        continue;
      }
      nextSnapshots.add(status);
    }
    List<SimStatus> immutableSnapshots =
        Collections.unmodifiableList(new ArrayList<>(nextSnapshots));

    SimStatus selected =
        selectPreferredOrDefaultDataOrFirst(immutableSnapshots, preferredSubscriptionId);
    String nextOperator;
    String nextSummary;
    int nextLevel;
    if (selected == null) {
      nextOperator = airplaneMode ? "飞行模式" : "无SIM卡";
      nextSummary = airplaneMode ? "飞行模式" : "无SIM卡";
      nextLevel = -1;
    } else {
      nextOperator = stateOperator(selected, airplaneMode);
      nextSummary = selected.summary;
      nextLevel = selected.level;
    }
    boolean changed =
        !immutableSnapshots.equals(currentSnapshots)
            || !nextOperator.equals(operator)
            || nextLevel != level
            || !nextSummary.equals(summary);
    currentSnapshots = immutableSnapshots;
    operator = nextOperator;
    level = nextLevel;
    summary = nextSummary;
    if (changed || notifyInitially) notifyChanged();
  }

  /** null means that full subscription enumeration was unavailable. */
  private List<SubscriptionInfo> readActiveSubscriptions() {
    if (!hasReadPhoneState() || subscriptionManager == null) return null;
    try {
      List<SubscriptionInfo> infos = subscriptionManager.getActiveSubscriptionInfoList();
      return infos == null ? new ArrayList<>() : new ArrayList<>(infos);
    } catch (SecurityException denied) {
      // Permission may be revoked between the check and this binder call.
      return null;
    } catch (RuntimeException ignored) {
      return null;
    }
  }

  private void reconcileBindings(Map<Integer, SubscriptionInfo> desired) {
    for (Integer key : new ArrayList<>(bindings.keySet())) {
      if (!desired.containsKey(key)) {
        SubscriptionBinding removed = bindings.remove(key);
        if (removed != null) unregisterTelephonyListeners(removed);
      }
    }
    for (Map.Entry<Integer, SubscriptionInfo> entry : desired.entrySet()) {
      SubscriptionBinding binding = bindings.get(entry.getKey());
      if (binding == null || binding.fallbackBinding != (entry.getValue() == null)) {
        if (binding != null) unregisterTelephonyListeners(binding);
        binding = createBinding(entry.getKey(), entry.getValue());
        bindings.put(entry.getKey(), binding);
        registerTelephonyListeners(binding);
      } else {
        binding.slotIndex = entry.getValue() == null ? -1 : entry.getValue().getSimSlotIndex();
      }
    }
  }

  private SubscriptionBinding createBinding(int key, SubscriptionInfo info) {
    int requestedSubscriptionId =
        info == null
            ? (key == FALLBACK_BINDING_KEY ? SubscriptionManager.INVALID_SUBSCRIPTION_ID : key)
            : info.getSubscriptionId();
    int subscriptionId = requestedSubscriptionId;
    int slotIndex = info == null ? -1 : info.getSimSlotIndex();
    boolean fallbackBinding = info == null;
    TelephonyManager base = (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE);
    // An unscoped manager is valid only for the platform-selected default fallback. When an
    // enumerated card has no available per-subscription API, keeping manager null prevents its
    // network name, service state, or signal from being falsely copied from another SIM.
    TelephonyManager manager = fallbackBinding ? base : null;
    if (requestedSubscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
      if (base != null && Build.VERSION.SDK_INT >= 24) {
        try {
          TelephonyManager perSubscription = base.createForSubscriptionId(requestedSubscriptionId);
          if (perSubscription != null) {
            manager = perSubscription;
          } else if (fallbackBinding) {
            subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
          }
        } catch (RuntimeException ignored) {
          if (fallbackBinding) subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
          else manager = null;
        }
      } else if (fallbackBinding) {
        // No public per-subscription manager is available, so do not identify the base manager as
        // belonging to the requested data/voice subscription.
        subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
      }
    }
    return new SubscriptionBinding(key, subscriptionId, slotIndex, manager, fallbackBinding);
  }

  @SuppressWarnings("deprecation")
  private void registerTelephonyListeners(SubscriptionBinding binding) {
    TelephonyManager manager = binding.manager;
    if (manager == null) return;
    if (Build.VERSION.SDK_INT >= 31) {
      Executor mainExecutor = command -> mainHandler.post(command);
      try {
        binding.signalCallback = new SignalStrengthTelephonyCallback(binding);
        manager.registerTelephonyCallback(mainExecutor, binding.signalCallback);
      } catch (RuntimeException ignored) {
        binding.signalCallback = null;
      }
      // Deliberately independent: permission/platform rejection for service state must not prevent
      // the signal callback (or vice versa) from being retained.
      try {
        binding.serviceCallback = new ServiceStateTelephonyCallback(binding);
        manager.registerTelephonyCallback(mainExecutor, binding.serviceCallback);
      } catch (RuntimeException ignored) {
        binding.serviceCallback = null;
      }
      return;
    }

    try {
      binding.legacySignalListener =
          new PhoneStateListener() {
            @Override
            public void onSignalStrengthsChanged(SignalStrength signalStrength) {
              cacheSignal(binding, signalStrength);
              scheduleRefresh(binding);
            }
          };
      manager.listen(binding.legacySignalListener, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS);
    } catch (RuntimeException ignored) {
      binding.legacySignalListener = null;
    }
    try {
      binding.legacyServiceListener =
          new PhoneStateListener() {
            @Override
            public void onServiceStateChanged(ServiceState serviceState) {
              cacheServiceState(binding, serviceState);
              scheduleRefresh(binding);
            }
          };
      manager.listen(binding.legacyServiceListener, PhoneStateListener.LISTEN_SERVICE_STATE);
    } catch (RuntimeException ignored) {
      binding.legacyServiceListener = null;
    }
  }

  @SuppressWarnings("deprecation")
  private void unregisterTelephonyListeners(SubscriptionBinding binding) {
    TelephonyManager manager = binding.manager;
    if (manager != null && Build.VERSION.SDK_INT >= 31) {
      if (binding.signalCallback != null) {
        try {
          manager.unregisterTelephonyCallback(binding.signalCallback);
        } catch (RuntimeException ignored) {
        }
      }
      if (binding.serviceCallback != null) {
        try {
          manager.unregisterTelephonyCallback(binding.serviceCallback);
        } catch (RuntimeException ignored) {
        }
      }
    }
    if (manager != null && binding.legacySignalListener != null) {
      try {
        manager.listen(binding.legacySignalListener, PhoneStateListener.LISTEN_NONE);
      } catch (RuntimeException ignored) {
      }
    }
    if (manager != null && binding.legacyServiceListener != null) {
      try {
        manager.listen(binding.legacyServiceListener, PhoneStateListener.LISTEN_NONE);
      } catch (RuntimeException ignored) {
      }
    }
    binding.signalCallback = null;
    binding.serviceCallback = null;
    binding.legacySignalListener = null;
    binding.legacyServiceListener = null;
  }

  private static void cacheSignal(SubscriptionBinding binding, SignalStrength strength) {
    binding.callbackSignalStrength = strength;
    binding.callbackSignalAtMs = strength == null ? -1 : SystemClock.elapsedRealtime();
  }

  private static void cacheServiceState(SubscriptionBinding binding, ServiceState state) {
    binding.callbackServiceState = state;
    if (effectiveServiceState(state) != ServiceState.STATE_IN_SERVICE) cacheSignal(binding, null);
  }

  private void scheduleRefresh(SubscriptionBinding binding) {
    mainHandler.post(
        () -> {
          if (started && bindings.get(binding.key) == binding) refreshFromDevice(false);
        });
  }

  @RequiresApi(31)
  private final class SignalStrengthTelephonyCallback extends TelephonyCallback
      implements TelephonyCallback.SignalStrengthsListener {
    private final SubscriptionBinding binding;

    SignalStrengthTelephonyCallback(SubscriptionBinding binding) {
      this.binding = binding;
    }

    @Override
    public void onSignalStrengthsChanged(SignalStrength signalStrength) {
      cacheSignal(binding, signalStrength);
      scheduleRefresh(binding);
    }
  }

  @RequiresApi(31)
  private final class ServiceStateTelephonyCallback extends TelephonyCallback
      implements TelephonyCallback.ServiceStateListener {
    private final SubscriptionBinding binding;

    ServiceStateTelephonyCallback(SubscriptionBinding binding) {
      this.binding = binding;
    }

    @Override
    public void onServiceStateChanged(ServiceState serviceState) {
      cacheServiceState(binding, serviceState);
      scheduleRefresh(binding);
    }
  }

  private static final class SubscriptionBinding {
    final int key;
    final int subscriptionId;
    int slotIndex;
    final TelephonyManager manager;
    final boolean fallbackBinding;
    SignalStrength callbackSignalStrength;
    long callbackSignalAtMs = -1;
    ServiceState callbackServiceState;
    TelephonyCallback signalCallback;
    TelephonyCallback serviceCallback;
    PhoneStateListener legacySignalListener;
    PhoneStateListener legacyServiceListener;

    SubscriptionBinding(
        int key,
        int subscriptionId,
        int slotIndex,
        TelephonyManager manager,
        boolean fallbackBinding) {
      this.key = key;
      this.subscriptionId = subscriptionId;
      this.slotIndex = slotIndex;
      this.manager = manager;
      this.fallbackBinding = fallbackBinding;
    }
  }

  private SimStatus readStatus(
      SubscriptionBinding binding,
      SubscriptionInfo info,
      int defaultDataSubscriptionId,
      boolean airplaneMode) {
    TelephonyManager manager = binding.manager;
    int simState = readSimState(manager);
    boolean noSim = simState == TelephonyManager.SIM_STATE_ABSENT;
    String networkName = readNetworkOperatorName(manager);
    String simName = readSimOperatorName(manager);
    String carrierName = readSubscriptionCarrierName(info);
    String operatorNumeric = readSimOperatorNumeric(manager, info);
    String operatorName = chooseOperator(networkName, simName, operatorNumeric, carrierName);

    ServiceState observedService = readServiceState(manager);
    if (observedService == null) observedService = binding.callbackServiceState;
    int serviceState = effectiveServiceState(observedService);
    boolean emergencyOnly = serviceState == ServiceState.STATE_EMERGENCY_ONLY;
    boolean registered = serviceState == ServiceState.STATE_IN_SERVICE;
    boolean serviceKnown = serviceState != SERVICE_UNKNOWN;
    // Network names may remain cached after service is lost; they are never registration proof.
    registered = registered && !airplaneMode && !noSim;
    CellularSignalPolicy.Radio servingRadio = servingRadio(manager, observedService);
    int currentLevel = readSignalLevel(manager, servingRadio);
    if (currentLevel < 0
        && binding.callbackSignalStrength != null
        && CellularSignalPolicy.cacheIsFresh(
            binding.callbackSignalAtMs, SystemClock.elapsedRealtime())) {
      currentLevel = signalLevel(binding.callbackSignalStrength, servingRadio);
    }
    // Polling can observe a loss of service before its callback; do not replay that old signal
    // when service returns but the next real signal snapshot is not available yet.
    if (airplaneMode || noSim || serviceState != ServiceState.STATE_IN_SERVICE) {
      cacheSignal(binding, null);
    }
    int signalLevel = signalLevelForState(airplaneMode, noSim, serviceState, currentLevel);

    String cardSummary =
        formatSummary(
            airplaneMode,
            noSim,
            serviceKnown,
            registered,
            emergencyOnly,
            operatorName,
            signalLevel);
    String label = readSubscriptionDisplayName(info);
    if (label.isEmpty()) label = !simName.isEmpty() ? simName : carrierName;
    if (label.isEmpty()) label = !operatorName.equals("未知运营商") ? operatorName : "SIM";
    return new SimStatus(
        binding.subscriptionId,
        info == null ? binding.slotIndex : info.getSimSlotIndex(),
        label,
        operatorName,
        carrierKeyForOperator(operatorName, operatorNumeric),
        signalLevel,
        binding.subscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID
            && binding.subscriptionId == defaultDataSubscriptionId,
        registered,
        emergencyOnly,
        serviceState,
        cardSummary);
  }

  private static SimStatus selectPreferredOrDefaultDataOrFirst(
      List<SimStatus> statuses, int preferredSubscriptionId) {
    if (preferredSubscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
      for (SimStatus status : statuses) {
        if (status.subscriptionId == preferredSubscriptionId) return status;
      }
    }
    for (SimStatus status : statuses) {
      if (status.defaultData) return status;
    }
    return statuses.isEmpty() ? null : statuses.get(0);
  }

  private static String stateOperator(SimStatus status, boolean airplaneMode) {
    if (airplaneMode) return "飞行模式";
    if ("无SIM卡".equals(status.summary)) return "无SIM卡";
    if (status.emergencyOnly) return "仅紧急呼叫";
    if (status.serviceState != SERVICE_UNKNOWN && !status.registered) return "无服务";
    return status.operator;
  }

  private int resolveDefaultDataSubscriptionId() {
    if (Build.VERSION.SDK_INT < 24) return SubscriptionManager.INVALID_SUBSCRIPTION_ID;
    try {
      return SubscriptionManager.getDefaultDataSubscriptionId();
    } catch (RuntimeException ignored) {
      return SubscriptionManager.INVALID_SUBSCRIPTION_ID;
    }
  }

  private int resolveDefaultSubscriptionId() {
    if (Build.VERSION.SDK_INT < 24) return SubscriptionManager.INVALID_SUBSCRIPTION_ID;
    try {
      int subscriptionId = SubscriptionManager.getDefaultVoiceSubscriptionId();
      if (subscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) return subscriptionId;
    } catch (RuntimeException ignored) {
    }
    try {
      return SubscriptionManager.getDefaultSubscriptionId();
    } catch (RuntimeException ignored) {
      return SubscriptionManager.INVALID_SUBSCRIPTION_ID;
    }
  }

  private static int fallbackBindingKey(int subscriptionId) {
    return subscriptionId == SubscriptionManager.INVALID_SUBSCRIPTION_ID
        ? FALLBACK_BINDING_KEY
        : subscriptionId;
  }

  private boolean hasReadPhoneState() {
    try {
      return context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE)
          == PackageManager.PERMISSION_GRANTED;
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  private boolean isAirplaneModeOn() {
    try {
      return Settings.Global.getInt(
              context.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0)
          != 0;
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  private static int readSimState(TelephonyManager manager) {
    if (manager == null) return TelephonyManager.SIM_STATE_UNKNOWN;
    try {
      return manager.getSimState();
    } catch (RuntimeException ignored) {
      return TelephonyManager.SIM_STATE_UNKNOWN;
    }
  }

  private static String readNetworkOperatorName(TelephonyManager manager) {
    if (manager == null) return "";
    try {
      return clean(manager.getNetworkOperatorName());
    } catch (RuntimeException ignored) {
      return "";
    }
  }

  private static String readSimOperatorName(TelephonyManager manager) {
    if (manager == null) return "";
    try {
      return clean(manager.getSimOperatorName());
    } catch (RuntimeException ignored) {
      return "";
    }
  }

  private static String readSimOperatorNumeric(TelephonyManager manager, SubscriptionInfo info) {
    if (manager != null) {
      try {
        String numeric = clean(manager.getSimOperator());
        if (numeric.matches("\\d{5,6}")) return numeric;
      } catch (RuntimeException ignored) {
      }
    }
    return subscriptionOperatorNumeric(info);
  }

  private static String subscriptionOperatorNumeric(SubscriptionInfo info) {
    if (info == null) return "";
    try {
      if (Build.VERSION.SDK_INT >= 29) {
        String mcc = clean(info.getMccString());
        String mnc = clean(info.getMncString());
        if (mcc.matches("\\d{3}") && mnc.matches("\\d{2,3}")) return mcc + mnc;
      }
      @SuppressWarnings("deprecation")
      int mcc = info.getMcc();
      @SuppressWarnings("deprecation")
      int mnc = info.getMnc();
      if (mcc >= 100 && mcc <= 999 && mnc >= 0 && mnc <= 999) {
        return String.format(java.util.Locale.ROOT, "%03d%02d", mcc, mnc);
      }
    } catch (RuntimeException ignored) {
    }
    return "";
  }

  private static String readSubscriptionDisplayName(SubscriptionInfo info) {
    if (info == null) return "";
    try {
      CharSequence name = info.getDisplayName();
      return name == null ? "" : clean(name.toString());
    } catch (RuntimeException ignored) {
      return "";
    }
  }

  private static String readSubscriptionCarrierName(SubscriptionInfo info) {
    if (info == null) return "";
    try {
      CharSequence name = info.getCarrierName();
      return name == null ? "" : clean(name.toString());
    } catch (RuntimeException ignored) {
      return "";
    }
  }

  private ServiceState readServiceState(TelephonyManager manager) {
    if (manager == null || Build.VERSION.SDK_INT < 26 || !hasReadPhoneState()) return null;
    try {
      return manager.getServiceState();
    } catch (SecurityException ignored) {
      // Some devices require additional location permission; keep that state unknown.
      return null;
    } catch (RuntimeException ignored) {
      // Unsupported/OEM telephony implementations must not crash the shell.
      return null;
    }
  }

  @SuppressWarnings("deprecation")
  private static int effectiveServiceState(ServiceState state) {
    if (state == null) return SERVICE_UNKNOWN;
    int voiceState = state.getState();
    if (voiceState == ServiceState.STATE_POWER_OFF) return voiceState;
    if (Build.VERSION.SDK_INT >= 30) {
      // getState() describes voice registration. A data-only SIM can still have real cellular
      // service. Ignore WLAN/IMS registration: Wi-Fi calling must not manufacture mobile bars.
      try {
        for (NetworkRegistrationInfo registration : state.getNetworkRegistrationInfoList()) {
          if (registration == null
              || registration.getTransportType() != AccessNetworkConstants.TRANSPORT_TYPE_WWAN)
            continue;
          boolean networkRegistered =
              Build.VERSION.SDK_INT >= 34
                  ? registration.isNetworkRegistered()
                  : registration.isRegistered();
          if (networkRegistered) return registeredServiceState(voiceState, true);
        }
      } catch (RuntimeException ignored) {
        // Older/OEM service snapshots can omit network-registration details.
      }
    }
    return voiceState;
  }

  private static CellularSignalPolicy.Radio servingRadio(
      TelephonyManager manager, ServiceState state) {
    if (Build.VERSION.SDK_INT >= 30 && state != null) {
      try {
        int voiceType = TelephonyManager.NETWORK_TYPE_UNKNOWN;
        for (NetworkRegistrationInfo registration : state.getNetworkRegistrationInfoList()) {
          if (registration == null
              || registration.getTransportType() != AccessNetworkConstants.TRANSPORT_TYPE_WWAN) {
            continue;
          }
          boolean registered =
              Build.VERSION.SDK_INT >= 34
                  ? registration.isNetworkRegistered()
                  : registration.isRegistered();
          if (!registered) continue;
          int type = registration.getAccessNetworkTechnology();
          if (CellularSignalPolicy.radioForNetworkType(type)
              == CellularSignalPolicy.Radio.UNKNOWN) {
            continue;
          }
          if ((registration.getDomain() & NetworkRegistrationInfo.DOMAIN_PS) != 0) {
            return CellularSignalPolicy.radioForNetworkType(type);
          }
          if ((registration.getDomain() & NetworkRegistrationInfo.DOMAIN_CS) != 0) voiceType = type;
        }
        if (voiceType != TelephonyManager.NETWORK_TYPE_UNKNOWN) {
          return CellularSignalPolicy.radioForNetworkType(voiceType);
        }
      } catch (RuntimeException ignored) {
        // OEM snapshots can omit registration details; try the same subscription's manager.
      }
    }
    if (manager != null && Build.VERSION.SDK_INT >= 24) {
      try {
        CellularSignalPolicy.Radio data =
            CellularSignalPolicy.radioForNetworkType(manager.getDataNetworkType());
        if (data != CellularSignalPolicy.Radio.UNKNOWN) return data;
      } catch (SecurityException ignored) {
        // Phone permission can be denied or revoked between snapshots.
      } catch (RuntimeException ignored) {
      }
      try {
        return CellularSignalPolicy.radioForNetworkType(manager.getVoiceNetworkType());
      } catch (SecurityException ignored) {
        // Keep the aggregate fallback when registration details are unavailable.
      } catch (RuntimeException ignored) {
      }
    }
    return CellularSignalPolicy.Radio.UNKNOWN;
  }

  private static int readSignalLevel(
      TelephonyManager manager, CellularSignalPolicy.Radio servingRadio) {
    if (manager == null || Build.VERSION.SDK_INT < 28) return -1;
    try {
      return signalLevel(manager.getSignalStrength(), servingRadio);
    } catch (SecurityException ignored) {
      return -1;
    } catch (RuntimeException ignored) {
      return -1;
    }
  }

  private static int signalLevel(SignalStrength strength, CellularSignalPolicy.Radio servingRadio) {
    if (strength == null) return -1;
    int systemLevel = -1;
    try {
      systemLevel = normalizeLevel(strength.getLevel());
    } catch (RuntimeException ignored) {
    }
    List<CellularSignalPolicy.Reading> readings = new ArrayList<>();
    if (Build.VERSION.SDK_INT >= 29) {
      try {
        for (CellSignalStrength cell : strength.getCellSignalStrengths()) {
          if (cell == null) continue;
          try {
            // getCellSignalStrengths() supplies valid platform readings. Do not require a
            // particular dBm metric: Android can calculate the level from RSRQ/SINR alone.
            readings.add(
                new CellularSignalPolicy.Reading(radioForCell(cell), cell.getLevel(), true));
          } catch (RuntimeException ignored) {
            // One unsupported radio must not discard the platform aggregate or another radio.
          }
        }
      } catch (RuntimeException ignored) {
      }
    }
    return CellularSignalPolicy.select(systemLevel, servingRadio, readings);
  }

  @RequiresApi(29)
  private static CellularSignalPolicy.Radio radioForCell(CellSignalStrength cell) {
    if (cell instanceof CellSignalStrengthLte) return CellularSignalPolicy.Radio.LTE;
    if (cell instanceof CellSignalStrengthNr) return CellularSignalPolicy.Radio.NR;
    if (cell instanceof CellSignalStrengthGsm) return CellularSignalPolicy.Radio.GSM;
    if (cell instanceof CellSignalStrengthWcdma) return CellularSignalPolicy.Radio.WCDMA;
    if (cell instanceof CellSignalStrengthTdscdma) return CellularSignalPolicy.Radio.TD_SCDMA;
    if (cell instanceof CellSignalStrengthCdma) return CellularSignalPolicy.Radio.CDMA;
    return CellularSignalPolicy.Radio.UNKNOWN;
  }

  private void notifyChanged() {
    if (Looper.myLooper() == Looper.getMainLooper()) {
      onChanged.run();
    } else {
      mainHandler.post(onChanged);
    }
  }

  static int registeredServiceState(int voiceState, boolean cellularRegistered) {
    if (voiceState == ServiceState.STATE_POWER_OFF) return voiceState;
    return cellularRegistered ? ServiceState.STATE_IN_SERVICE : voiceState;
  }

  static int signalLevelForState(
      boolean airplaneMode, boolean noSim, int serviceState, int observedLevel) {
    return airplaneMode || noSim || serviceState != ServiceState.STATE_IN_SERVICE
        ? -1
        : normalizeLevel(observedLevel);
  }

  static int normalizeLevel(int value) {
    return value >= 0 && value <= 4 ? value : -1;
  }

  static String chooseOperator(String networkName, String simName) {
    String sim = clean(simName);
    if (!sim.isEmpty()) return sim;
    String network = clean(networkName);
    return network.isEmpty() ? "未知运营商" : network;
  }

  static String chooseOperator(
      String networkName,
      String simName,
      String simOperatorNumeric,
      String subscriptionCarrierName) {
    String sim = clean(simName);
    CarrierKey simKey = carrierKeyForCarrierName(sim);
    if (simKey != CarrierKey.UNKNOWN) return carrierNameForKey(simKey);
    if (isMeaningfulCarrierName(sim)) return sim;

    String subscription = clean(subscriptionCarrierName);
    CarrierKey subscriptionKey = carrierKeyForCarrierName(subscription);
    if (subscriptionKey != CarrierKey.UNKNOWN) return carrierNameForKey(subscriptionKey);
    if (isMeaningfulCarrierName(subscription)) return subscription;

    // Prefer this SIM's actual MCC/MNC to the visited network when roaming. Subscription display
    // names can be user aliases, so readStatus deliberately never uses them as operator evidence.
    String mapped = chineseOperatorForMccMnc(simOperatorNumeric);
    if (!mapped.isEmpty()) return mapped;

    String network = clean(networkName);
    CarrierKey networkKey = carrierKeyForCarrierName(network);
    if (networkKey != CarrierKey.UNKNOWN) return carrierNameForKey(networkKey);
    if (isMeaningfulCarrierName(network)) return network;

    return "未知运营商";
  }

  private static boolean isMeaningfulCarrierName(String value) {
    return !value.isEmpty() && !value.matches("\\d+");
  }

  private static CarrierKey carrierKeyForCarrierName(String value) {
    String normalized = clean(value).toUpperCase(java.util.Locale.ROOT).replaceAll("[\\s._-]+", "");
    switch (normalized) {
      case "中国移动":
      case "CHINAMOBILE":
      case "CMCC":
        return CarrierKey.CHINA_MOBILE;
      case "中国联通":
      case "CHINAUNICOM":
      case "CHNUNICOM":
      case "CUCC":
        return CarrierKey.CHINA_UNICOM;
      case "中国电信":
      case "CHINATELECOM":
      case "CHNCT":
      case "CTCC":
        return CarrierKey.CHINA_TELECOM;
      case "中国广电":
      case "CHINABROADNET":
      case "CBNET":
        return CarrierKey.CHINA_BROADNET;
      default:
        return CarrierKey.UNKNOWN;
    }
  }

  private static String carrierNameForKey(CarrierKey key) {
    switch (key) {
      case CHINA_MOBILE:
        return "中国移动";
      case CHINA_UNICOM:
        return "中国联通";
      case CHINA_TELECOM:
        return "中国电信";
      case CHINA_BROADNET:
        return "中国广电";
      case UNKNOWN:
      default:
        return "未知运营商";
    }
  }

  static CarrierKey carrierKeyForOperator(String operatorName, String operatorNumeric) {
    String name = clean(operatorName);
    CarrierKey named = carrierKeyForCarrierName(name);
    if (named != CarrierKey.UNKNOWN) return named;
    if (isMeaningfulCarrierName(name)) return CarrierKey.UNKNOWN;
    return carrierKeyForMccMnc(operatorNumeric);
  }

  /** Returns a normalized key only for explicitly recognized mainland-China MCC/MNCs. */
  static CarrierKey carrierKeyForMccMnc(String operatorNumeric) {
    String numeric = clean(operatorNumeric);
    if (!numeric.matches("\\d{5,6}") || !numeric.startsWith("460")) {
      return CarrierKey.UNKNOWN;
    }
    String mnc = numeric.substring(3);
    if (mnc.length() != 2) return CarrierKey.UNKNOWN;
    switch (mnc) {
      case "00":
      case "02":
      case "04":
      case "07":
      case "08":
      case "13":
        return CarrierKey.CHINA_MOBILE;
      case "01":
      case "06":
      case "09":
        return CarrierKey.CHINA_UNICOM;
      case "03":
      case "05":
      case "11":
        return CarrierKey.CHINA_TELECOM;
      case "15":
        return CarrierKey.CHINA_BROADNET;
      default:
        return CarrierKey.UNKNOWN;
    }
  }

  static String chineseOperatorForMccMnc(String operatorNumeric) {
    switch (carrierKeyForMccMnc(operatorNumeric)) {
      case CHINA_MOBILE:
        return "中国移动";
      case CHINA_UNICOM:
        return "中国联通";
      case CHINA_TELECOM:
        return "中国电信";
      case CHINA_BROADNET:
        return "中国广电";
      case UNKNOWN:
      default:
        return "";
    }
  }

  static String formatCardsSummary(List<SimStatus> statuses) {
    if (statuses == null || statuses.isEmpty()) return "无SIM卡";
    StringBuilder out = new StringBuilder();
    for (SimStatus status : statuses) {
      if (status == null) continue;
      if (out.length() > 0) out.append('\n');
      out.append(status.slotLabel);
      if (status.defaultData) out.append("（默认数据卡）");
      out.append(" · ").append(status.summary.isEmpty() ? status.operator : status.summary);
    }
    return out.length() == 0 ? "无SIM卡" : out.toString();
  }

  static String formatSummary(
      boolean airplaneMode,
      boolean noSim,
      boolean serviceKnown,
      boolean inService,
      boolean emergencyOnly,
      String operator,
      int signalLevel) {
    if (airplaneMode) return "飞行模式";
    if (noSim) return "无SIM卡";
    if (emergencyOnly) return "仅紧急呼叫";
    String name = clean(operator);
    if (name.isEmpty()) name = "未知运营商";
    if (!serviceKnown) return name + " · 网络状态未知";
    if (!inService) return "无服务";
    int normalized = normalizeLevel(signalLevel);
    return normalized < 0 ? name + " · 信号未知" : name + " · 信号 " + normalized + "/4";
  }

  private static String clean(String value) {
    return value == null ? "" : value.trim();
  }
}
