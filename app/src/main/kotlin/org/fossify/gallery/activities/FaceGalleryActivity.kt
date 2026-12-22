package org.fossify.gallery.activities

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.runBlocking
import org.fossify.commons.extensions.getProperTextColor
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
    private val thumbnailCache = HashMap<String, Bitmap?>()
    private val mainHandler = Handler(Looper.getMainLooper())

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
                AlertDialog.Builder(this@FaceGalleryActivity)
                    .setTitle("স্ক্যান করার নিয়ম")
                    .setItems(
                        arrayOf(
                            "শুধু নতুন ছবি স্ক্যান করুন",
                            "সব মুছে নতুন করে স্ক্যান করুন"
                        )
                    ) { _, which ->
                        if (which == 0) {
                            startScan()
                        } else {
                            confirmClearAndScan()
                        }
                    }
                    .show()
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

    override fun onResume() {
        super.onResume()
        if (!isScanning && ::searchEditText.isInitialized) {
            loadFaces(searchEditText.text.toString().trim())
        }
    }

    private fun confirmClearAndScan() {
        AlertDialog.Builder(this@FaceGalleryActivity)
            .setTitle("নিশ্চিত করুন")
            .setMessage("আগের সব সেভ করা মুখ মুছে নতুন করে স্ক্যান করা হবে। চালিয়ে যাবেন?")
            .setPositiveButton("হ্যাঁ, মুছে স্ক্যান করুন") { _, _ ->
                Thread {
                    runBlocking {
                        searchHelper.clearAllFaces()
                    }
                    mainHandler.post {
                        thumbnailCache.clear()
                        displayedGroups = emptyList()
                        facesListView.adapter = null
                        Toast.makeText(
                            this@FaceGalleryActivity,
                            "পুরোনো ডেটা মুছে ফেলা হয়েছে",
                            Toast.LENGTH_SHORT
                        ).show()
                        startScan()
                    }
                }.start()
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun startScan() {
        isScanning = true
        stopButton.visibility = View.VISIBLE
        Toast.makeText(
            this@FaceGalleryActivity,
            "সব ছবি স্ক্যান শুরু হচ্ছে...",
            Toast.LENGTH_SHORT
        ).show()
        scanPhoneImages()
    }

    private fun loadFaces(query: String) {
        Thread {
            val results = runBlocking { searchHelper.searchByName(query) }
                .filter { it.faceInfo != "NO_FACE" }
            val groups = results
                .groupBy { if (it.personId > 0) it.personId else it.id.toInt() }
                .values
                .toList()
            displayedGroups = groups
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (groups.isEmpty()) {
                    facesListView.adapter = null
                    Toast.makeText(
                        this@FaceGalleryActivity,
                        "কোনো মুখ পাওয়া যায়নি",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    facesListView.adapter = PersonGroupAdapter(groups)
                }
            }
        }.start()
    }

    private inner class PersonGroupAdapter(
        private val groups: List<List<SavedFace>>
    ) : BaseAdapter() {
        override fun getCount(): Int = groups.size
        override fun getItem(position: Int): Any = groups[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = (convertView as? LinearLayout) ?: LinearLayout(this@FaceGalleryActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(16, 16, 16, 16)
            }

            val group = groups[position]
            val first = group.first()
            val pid = if (first.personId > 0) first.personId else first.id.toInt()
            val name = first.personName.ifBlank { "অজানা মানুষ" }

            val imageView: ImageView
            val textView: TextView
            if (row.childCount == 2) {
                imageView = row.getChildAt(0) as ImageView
                textView = row.getChildAt(1) as TextView
            } else {
                imageView = ImageView(this@FaceGalleryActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(150, 150)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                }
                textView = TextView(this@FaceGalleryActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    textSize = 16f
                    setPadding(24, 0, 0, 0)
                }
                row.addView(imageView)
                row.addView(textView)
            }

            textView.setTextColor(getProperTextColor())
            textView.text = "মানুষ #$pid\nনাম: $name | ${group.size} টি ছবি"

            val path = first.imagePath
            imageView.tag = path
            val cached = thumbnailCache[path]
            if (cached != null) {
                imageView.setImageBitmap(cached)
            } else {
                imageView.setImageResource(android.R.drawable.ic_menu_gallery)
                Thread {
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = 8
                    }
                    val bitmap = BitmapFactory.decodeFile(path, options)
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        thumbnailCache[path] = bitmap
                        if (imageView.tag == path && bitmap != null) {
                            imageView.setImageBitmap(bitmap)
                        }
                    }
                }.start()
            }

            return row
        }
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
                        mainHandler.post {
                            if (isFinishing || isDestroyed) return@post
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

    private fun decodeSampledBitmap(path: String): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        val sampleSize = when {
            maxDim > 2000 -> 4
            maxDim > 1000 -> 2
            else -> 1
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeFile(path, options)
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

                    if (runBlocking { searchHelper.isImageScanned(path) }) continue

                    val bitmap = decodeSampledBitmap(path)
                    if (bitmap != null) {
                        val latch = CountDownLatch(1)
                        detectorHelper.detectFaces(bitmap) { faces ->
                            if (faces.isNotEmpty()) {
                                runBlocking {
                                    for (face in faces) {
                                        val embedding = embeddingHelper.getEmbeddingFromFace(
                                            bitmap,
                                            face
                                        )
                                        searchHelper.saveFace(
                                            imagePath = path,
                                            personName = "অজানা মানুষ",
                                            faceInfo = "${faces.size} টি মুখ",
                                            embedding = embedding
                                        )
                                    }
                                }
                            } else {
                                runBlocking {
                                    searchHelper.saveFace(
                                        imagePath = path,
                                        personName = "",
                                        faceInfo = "NO_FACE",
                                        embedding = null
                                    )
                                }
                            }
                            latch.countDown()
                        }
                        latch.await()
                        bitmap.recycle()
                        count++
                        if (count % batchSize == 0) {
                            mainHandler.post {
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
            mainHandler.post {
                if (isScanning) {
                    Toast.makeText(
                        this@FaceGalleryActivity,
                        "স্ক্যান শেষ! মোট $count টি নতুন ছবি দেখা হয়েছে",
                        Toast.LENGTH_LONG
                    ).show()
                }
                isScanning = false
                stopButton.visibility = View.GONE
                loadFaces(searchEditText.text.toString().trim())
            }
        }.start()
    }
}
