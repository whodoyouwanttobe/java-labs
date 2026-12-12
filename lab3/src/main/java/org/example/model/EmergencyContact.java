package org.example.model;

public class EmergencyContact extends Contact {

    private static final long serialVersionUID = 1L;

    public EmergencyContact(String name, String phone, String email, String organization) {
        super(name, phone, email, organization);
    }

    @Override
    public String getType() {
        return "Emergency";
    }
}
