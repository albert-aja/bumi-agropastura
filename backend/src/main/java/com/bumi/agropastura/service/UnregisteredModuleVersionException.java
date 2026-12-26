package com.bumi.agropastura.service;

/** A config row points at a module version this build does not contain. Retrying cannot help. */
public class UnregisteredModuleVersionException extends IllegalStateException {
    public UnregisteredModuleVersionException(String moduleKey, int moduleVersion) {
        super("unregistered module version: " + moduleKey + "@" + moduleVersion);
    }
}
