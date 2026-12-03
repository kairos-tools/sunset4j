package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.core.Outcome;
import io.github.kairostools.sunset4j.core.SunsetEndpoint;

/** Told about every call to a deprecated endpoint while the request is being handled, so it must not do I/O. */
interface CallObserver {

    void onCall(SunsetEndpoint endpoint, String caller, Outcome outcome);
}
