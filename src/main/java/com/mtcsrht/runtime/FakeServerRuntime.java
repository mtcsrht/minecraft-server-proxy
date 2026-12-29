package com.mtcsrht.runtime;

import com.mtcsrht.routing.Backend;

public class FakeServerRuntime implements  ServerRuntime{

    @Override
    public void start(Backend backend) {

    }

    @Override
    public void stop(Backend backend) {

    }

    @Override
    public boolean isReady(Backend backend) {
        return false;
    }
}
