package com.mtcsrht.runtime;

import com.mtcsrht.routing.Backend;

public interface ServerRuntime {

    void start(Backend backend);

    void stop(Backend backend);

    boolean isReady(Backend backend);

}
