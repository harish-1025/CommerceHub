package com.commercehub.inventory.exception;

public class InventoryConflict extends RuntimeException {
    public InventoryConflict(String message) {
        super(message);
    }
}
