package org.fossify.gallery.activities

import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.Toast
import kotlinx.coroutines.runBlocking
import org.fossify.gallery.R
import org.fossify.gallery.databases.SavedFace
import org.fossify.gallery.helpers.FaceDetectorHelper
import org.fossify.gallery.helpers.FaceEmbeddingHelper
import org.fossify.gallery.helpers.FaceSearchHelper
import java.util.concurrent.CountDownLatch
class FaceGalleryActivity : SimpleActivity() {
    private lateinit var searchHelper: FaceSearchHelper
    private lateinit var detectorHelper: FaceDetectorHelper
    private lateinit var embeddingHelper: FaceEmbeddingHelper
    private lateinit var stopButton: Button
    private lateinit var searchEditText: EditText
    private lateinit var facesListView: ListView
    private var isScanning = false
    private var displayedGroups: List<List<SavedFace>> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_face_gallery)
        title = "মুখ গ্যালারি"

        searchHelper = FaceSearchHelper(this)
        detectorHelper = FaceDetectorHelper()
        embeddingHelper = FaceEmbeddingHelper(this)

        searchEditText = findViewById(R.id.searchEditText)
        val searchButton = findViewById<Button>(R.id.searchButton)
        val scanButton = findViewById<Button>(R.id.scanButton)
        stopButton = findViewById(R.id.stopButton)
        facesListView = findViewById(R.id.facesListView)

        // বোতামের লেখা বদলে দেওয়া হলো যাতে বোঝা যায় সব ছবি স্ক্যান হবে
        scanButton.text = "সব ছবি স্ক্যান করুন"

        searchButton.setOnClickListener {
            val query = searchEditText.text.toString().trim()
            loadFaces(query)
        }

        facesListView.setOnItemClickListener { _, _, position, _ ->
            val group = displayedGroups.getOrNull(position) ?: return@setOnItemClickListener
            val first = group.first()
            val pid = if (first.personId > 0) first.personId else first.id.toInt()
            val name = first.personName.ifBlank { "মানুষ #$pid" }
            val intent = Intent(this, PersonPhotosActivity::class.java).apply {
                putExtra("person_id", pid)
                putExtra("person_name", name)
            }
            startActivity(intent)
        }

        facesListView.setOnItemLongClickListener { _, _, position, _ ->
            val group = displayedGroups.getOrNull(position) ?: return@setOnItemLongClickListener false
            showRenameDialog(group)
            true
        }

        scanButton.setOnClickListener {
            if (!isScanning) {
                isScanning = true
                stopButton.visibility = View.VISIBLE
                Toast.makeText(
                    this@FaceGalleryActivity,
                    "সব ছবি স্ক্যান শুরু হচ্ছে...",
                    Toast.LENGTH_SHORT
                ).show()
                scanPhoneImages()
            }
        }

        stopButton.setOnClickListener {
            isScanning = false
            stopButton.visibility = View.GONE
            Toast.makeText(
                this@FaceGalleryActivity,
                "স্ক্যান থামানো হলো",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun loadFaces(query: String) {
        Thread {
            val results = runBlocking { searchHelper.searchByName(query) }
            val groups = results
                .groupBy { if (it.personId > 0) it.personId else it.id.toInt() }
                .values
                .toList()
            displayedGroups = groups
            val labels = groups.map { group ->
                val first = group.first()
                val name = first.personName.ifBlank { "অজানা মানুষ" }
                val pid = if (first.personId > 0) first.personId else first.id.toInt()
                "মানুষ #$pid | নাম: $name | ${group.size} টি ছবি"
            }
            Handler(Looper.getMainLooper()).post {
                facesListView.adapter = ArrayAdapter(
                    this@FaceGalleryActivity,
                    android.R.layout.simple_list_item_1,
                    labels
                )
                if (labels.isEmpty()) {
                    Toast.makeText(
                        this@FaceGalleryActivity,
                        "কোনো মুখ পাওয়া যায়নি",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }.start()
    }

    private fun showRenameDialog(group: List<SavedFace>) {
        val first = group.first()
        val pid = if (first.personId > 0) first.personId else first.id.toInt()

        val input = EditText(this).apply {
            hint = "নতুন নাম লিখুন"
            if (first.personName != "অজানা মানুষ" && first.personName.isNotBlank()) {
                setText(first.personName)
            }
        }

        AlertDialog.Builder(this)
            .setTitle("মানুষ #$pid -এর নাম দিন")
            .setView(input)
            .setPositiveButton("সেভ করুন") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty()) {
                    Thread {
                        runBlocking {
                            searchHelper.renamePerson(pid, newName)
                        }
                        Handler(Looper.getMainLooper()).post {
                            Toast.makeText(
                                this@FaceGalleryActivity,
                                "নাম সেভ হয়েছে: $newName",
                                Toast.LENGTH_SHORT
                            ).show()
                            loadFaces(searchEditText.text.toString().trim())
                        }
                    }.start()
                }
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        embeddingHelper.close()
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
                while (it.moveToNext() && isScanning) {
                    val path = it.getString(columnIndex)

                    // আগে স্ক্যান করা ছবি বাদ দেওয়া হচ্ছে
                    if (runBlocking { searchHelper.isImageScanned(path) }) continue

                    val options = BitmapFactory.Options().apply {
                        inSampleSize = 4
                    }
                    val bitmap = BitmapFactory.decodeFile(path, options)
                    if (bitmap != null) {
                        detectorHelper.detectFaces(bitmap) { faces ->
                            if (faces.isNotEmpty()) {
                                Thread {
                                    runBlocking {
                                        for (face in faces) {
                                            val embedding = embeddingHelper.getEmbeddingFromFace(
                                                bitmap,
                                                face.boundingBox
                                            )
                                            searchHelper.saveFace(
                                                imagePath = path,
                                                personName = "অজানা মানুষ",
                                                faceInfo = "${faces.size} টি মুখ",
                                                embedding = embedding
                                            )
                                        }
                                    }
                                }.start()
                            }
                        }
                        count++
                        if (count % batchSize == 0) {
                            Handler(Looper.getMainLooper()).post {
                                Toast.makeText(
                                    this@FaceGalleryActivity,
                                    "স্ক্যান চলছে... $count টি নতুন ছবি দেখা হয়েছে",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            Thread.sleep(500)
                        }
                    }
                }
            }
            Handler(Looper.getMainLooper()).post {
                if (isScanning) {
                    Toast.makeText(
                        this@FaceGalleryActivity,
                        "স্ক্যান শেষ! মোট $count টি নতুন ছবি দেখা হয়েছে",
                        Toast.LENGTH_LONG
                    ).show()
                }
                isScanning = false
                stopButton.visibility = View.GONE
                // স্ক্যান শেষ হলে নিজে থেকেই তালিকা লোড হবে
                loadFaces(searchEditText.text.toString().trim())
            }
        }.start()
    }
}
