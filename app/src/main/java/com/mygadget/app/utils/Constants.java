package com.mygadget.app.utils;

import com.mygadget.app.BuildConfig;

public class Constants {
    /**
     * Base URL REST API. Nilainya berasal dari gradle.properties
     * (MYGADGET_API_BASE_URL) supaya bisa diganti tanpa mengubah kode.
     */
    public static final String BASE_URL = BuildConfig.API_BASE_URL;
}
