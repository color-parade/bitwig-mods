package com.colorparade.batchrender;

import bitwig.obf.CNg; // a plain boolean value a checkbox can show and change

import java.util.function.Consumer;

/** A dialog checkbox's value: Bitwig's boolean value, saved whenever the user changes it. */
public final class OptionValue extends CNg {
    private final Consumer<Boolean> save;

    public OptionValue(boolean initial, Consumer<Boolean> save) {
        super(initial);
        this.save = save;
    }

    @Override
    public void setBoolValue(boolean value) {
        super.setBoolValue(value);
        try {
            save.accept(value);
        } catch (Throwable t) {
            Config.MOD.log("could not save a dialog option", t);
        }
    }
}
