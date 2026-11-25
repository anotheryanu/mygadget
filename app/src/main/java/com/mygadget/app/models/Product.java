package com.mygadget.app.models;

public class Product {
    private int id;
    private String name;
    private String brand;
    private double price;
    private int stock;
    private String image_url;
    private String description;

    public int getId() { return id; }
    public String getName() { return name; }
    public String getBrand() { return brand; }
    public double getPrice() { return price; }
    public int getStock() { return stock; }
    public String getImage_url() { return image_url; }
    public String getDescription() { return description; }
}