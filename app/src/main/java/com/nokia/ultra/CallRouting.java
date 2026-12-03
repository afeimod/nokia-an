package com.nokia.ultra;

/** Keeps external dialer choices from routing straight back into the handset shell. */
final class CallRouting {
  private CallRouting() {}

  static boolean isExternalDialer(
      String ownPackage,
      String candidatePackage,
      String activityName,
      boolean exported,
      boolean enabled) {
    return ownPackage != null
        && candidatePackage != null
        && !candidatePackage.isEmpty()
        && activityName != null
        && !activityName.isEmpty()
        && !ownPackage.equals(candidatePackage)
        && exported
        && enabled;
  }
}
