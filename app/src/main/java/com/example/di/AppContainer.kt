package com.example.di

import android.content.Context
import com.example.data.local.CampusDatabase
import com.example.data.local.DataStoreSessionStorage
import com.example.data.local.StoredSession
import com.example.data.remote.CampusApiService
import com.example.data.remote.DynamicBaseUrlInterceptor
import com.example.data.repository.CampusRepository
import com.example.data.repository.DefaultCampusRepository
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val database: CampusDatabase = CampusDatabase.getInstance(context)
    private val sessionStorage = DataStoreSessionStorage(context)

    private lateinit var repositoryRef: DefaultCampusRepository

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .addInterceptor(
            DynamicBaseUrlInterceptor(
                baseUrlProvider = {
                    if (::repositoryRef.isInitialized) repositoryRef.currentBaseUrl()
                    else StoredSession.DEFAULT_BASE_URL
                },
                tokenProvider = {
                    if (::repositoryRef.isInitialized) repositoryRef.currentAccessToken()
                    else null
                }
            )
        )
        .addInterceptor(
            HttpLoggingInterceptor().apply {
                // BASIC исключает печать заголовка Authorization с токеном в логах
                level = HttpLoggingInterceptor.Level.BASIC
            }
        )
        .build()

    private val apiService: CampusApiService = Retrofit.Builder()
        .baseUrl("${StoredSession.DEFAULT_BASE_URL}/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(CampusApiService::class.java)

    val repository: CampusRepository = DefaultCampusRepository(
        api = apiService,
        snapshotDao = database.roomSnapshotDao(),
        sessionStorage = sessionStorage,
        moshi = moshi
    ).also { repositoryRef = it }
}
