package org.fossify.gallery.activities

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.Toast
import kotlinx.coroutines.runBlocking
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.gallery.R
import org.fossify.gallery.helpers.FaceDetectorHelper
import org.fossify.gallery.helpers.FaceSearchHelper

class FaceGalleryActivity : BaseSimpleActivity() {
    private lateinit var searchHelper: FaceSearchHelper
    private lateinit var detectorHelper: FaceDetectorHelper
    private var isScanning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_face_gallery)
        title = "মুখ গ্যালারি"

        searchHelper = FaceSearchHelper(this)
        detectorHelper = FaceDetectorHelper()

        val searchEditText = findViewById<EditText>(R.id.searchEditText)
        val searchButton = findViewById<Button>(R.id.searchButton)
        val scanButton = findViewById<Button>(R.id.scanButton)
        val stopButton = findViewById<Button>(R.id.stopButton)
        val facesListView = findViewById<ListView>(R.id.facesListView)

        searchButton.setOnClickListener {
            val query = searchEditText.text.toString().trim()
            Thread {
                val results = runBlocking { searchHelper.searchByName(query) }
                val names = results.map { "${it.personName} - ${it.imagePath}" }
                Handler(Looper.getMainLooper()).post {
                    facesListView.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, names)
                }
            }.start()
        }

        scanButton.setOnClickListener {
            if (!isScanning) {
                isScanning = true
                stopButton.visibility = android.view.View.VISIBLE
                Toast.makeText(this, "স্ক্যান শুরু (প্রথমে ৫০টি ছবি)", Toast.LENGTH_SHORT).show()
                scanPhoneImages()
            }
        }

        stopButton.setOnClickListener {
            isScanning = false
            stopButton.visibility = android.view.View.GONE
            Toast.makeText(this, "স্ক্যান থামানো হলো", Toast.LENGTH_SHORT).show()
        }
    }

    private fun scanPhoneImages() {
        Thread {
            val projection = arrayOf(MediaStore.Images.Media.DATA)
            val cursor = contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                null
            )
            var count = 0
            val batchSize = 10

            cursor?.use {
                val columnIndex = it.getColumnIndexOrThrow(MediaStore.Images.Media.DATA)
                while (it.moveToNext() && count < 50 && isScanning) {
                    val path = it.getString(columnIndex)
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = 4
                    }
                    val bitmap = BitmapFactory.decodeFile(path, options)
                    if (bitmap != null) {
                        detectorHelper.detectFaces(bitmap) { faces ->
                            if (faces.isNotEmpty()) {
                                Thread {
                                    runBlocking {
                                        searchHelper.saveFace(path, "অজানা মানুষ", "${faces.size} টি মুখ")
                                    }
                                }.start()
                            }
                        }
                        count++
                        if (count % batchSize == 0) {
                            Thread.sleep(500)
                        }
                    }
                }
            }
            Handler(Looper.getMainLooper()).post {
                if (isScanning) {
                    Toast.makeText(this, "স্ক্যান শেষ! $count টি ছবি দেখা হয়েছে", Toast.LENGTH_LONG).show()
                }
                isScanning = false
                stopButton.visibility = android.view.View.GONE
            }
        }.start()
    }
}
