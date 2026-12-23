package org.fossify.gallery.activities

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.runBlocking
import org.fossify.gallery.R
import org.fossify.gallery.databases.FaceDatabase
import org.fossify.gallery.databases.SavedFace
import java.io.File

class PersonPhotosActivity : SimpleActivity() {

    private val bitmapCache = HashMap<String, Bitmap?>()
    private var displayedPhotos: List<SavedFace> = emptyList()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentPersonId = -1
    private var currentPersonName = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_person_photos)

        currentPersonId = intent.getIntExtra("person_id", -1)
        currentPersonName = intent.getStringExtra("person_name") ?: "মানুষ #$currentPersonId"
        title = "মুখ গ্যালারি"

        val gridView = findViewById<GridView>(R.id.photosGridView)

        gridView.setOnItemClickListener { _, _, position, _ ->
            val photo = displayedPhotos.getOrNull(position) ?: return@setOnItemClickListener
            showFullPhoto(photo.imagePath)
        }

        gridView.setOnItemLongClickListener { _, _, position, _ ->
            val photo = displayedPhotos.getOrNull(position) ?: return@setOnItemLongClickListener false
            showPhotoOptions(photo)
            true
        }

        loadPhotos()
    }

    private fun loadPhotos() {
        val nameText = findViewById<TextView>(R.id.personNameText)
        val gridView = findViewById<GridView>(R.id.photosGridView)

        nameText.text = "$currentPersonName — ছবি লোড হচ্ছে..."

        Thread {
            val dao = FaceDatabase.getInstance(this).savedFaceDao()
            val allFaces = runBlocking { dao.getAllFaces() }
            val filtered = allFaces.filter { face ->
                val pid = if (face.personId > 0) face.personId else face.id.toInt()
                pid == currentPersonId
            }

            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (filtered.isEmpty()) {
                    displayedPhotos = emptyList()
                    gridView.adapter = null
                    nameText.text = "$currentPersonName — কোনো ছবি পাওয়া যায়নি"
                } else {
                    displayedPhotos = filtered
                    nameText.text = "$currentPersonName — ${filtered.size} টি ছবি"
                    gridView.adapter = PhotoGridAdapter(filtered)
                }
            }
        }.start()
    }

    private fun showPhotoOptions(photo: SavedFace) {
        val options = arrayOf("ফোল্ডারে কপি করুন", "ফোল্ডারে মুভ করুন", "গ্রুপ থেকে বাদ দিন")
        AlertDialog.Builder(this)
            .setTitle("ছবির কাজ বেছে নিন")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> pickTargetFolder(photo.imagePath, move = false)
                    1 -> pickTargetFolder(photo.imagePath, move = true)
                    2 -> confirmRemovePhoto(photo.imagePath)
                }
            }
            .show()
    }

    private fun pickTargetFolder(path: String, move: Boolean) {
        val currentFile = File(path)
        val currentFolder = currentFile.parentFile

        // ফোনের সাধারণ ফোল্ডারগুলো (Pictures, DCIM, Download) ও তাদের ভেতরের সব ফোল্ডার বের করা
        val folders = ArrayList<File>()
        val root = android.os.Environment.getExternalStorageDirectory()
        val candidates = listOf(
            File(root, "Pictures"),
            File(root, "DCIM"),
            File(root, "Download")
        )
        for (dir in candidates) {
            collectFolders(dir, folders, depth = 0)
        }

        if (folders.isEmpty()) {
            Toast.makeText(this, "কোনো ফোল্ডার পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
            return
        }

        val names = folders.map {
            it.absolutePath.replace(root.absolutePath, "ফোন")
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(if (move) "কোথায় মুভ করবেন?" else "কোথায় কপি করবেন?")
            .setItems(names) { _, which ->
                val targetFolder = folders[which]
                if (targetFolder == currentFolder) {
                    Toast.makeText(this, "ছবিটা ইতিমধ্যেই এই ফোল্ডারেই আছে", Toast.LENGTH_SHORT).show()
                    return@setItems
                }
                performCopyOrMove(path, targetFolder, move)
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun collectFolders(dir: File, out: ArrayList<File>, depth: Int) {
        if (depth > 2 || !dir.exists() || !dir.isDirectory) return
        out.add(dir)
        dir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.forEach {
            collectFolders(it, out, depth + 1)
        }
    }

    private fun performCopyOrMove(path: String, targetFolder: File, move: Boolean) {
        Thread {
            try {
                val source = File(path)
                if (!source.exists()) {
                    mainHandler.post {
                        Toast.makeText(this, "মূল ছবিটা পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
                    }
                    return@Thread
                }
                if (!targetFolder.exists()) targetFolder.mkdirs()

                val dest = File(targetFolder, source.name)
                source.copyTo(dest, overwrite = true)
                if (move) {
                    source.delete()
                }

                // ডেটাবেসের পথও বদলে দিচ্ছি, যাতে নতুন ফোল্ডার থেকেও ছবিটা দেখা যায়
                val dao = FaceDatabase.getInstance(this).savedFaceDao()
                runBlocking {
                    dao.deleteByPath(path)
                }
                val oldFace = displayedPhotos.firstOrNull { it.imagePath == path }
                if (oldFace != null) {
                    val newFace = oldFace.copy(imagePath = dest.absolutePath)
                    runBlocking { dao.insertFace(newFace) }
                }

                mainHandler.post {
                    Toast.makeText(
                        this,
                        if (move) "ছবি মুভ হয়েছে" else "ছবি কপি হয়েছে",
                        Toast.LENGTH_SHORT
                    ).show()
                    loadPhotos()
                }
            } catch (e: Exception) {
                mainHandler.post {
                    Toast.makeText(this, "কাজটা শেষ করা যায়নি: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun confirmRemovePhoto(path: String) {
        AlertDialog.Builder(this)
            .setTitle("ছবি বাদ দেবেন?")
            .setMessage("এই ছবিটা ভুল গ্রুপে থাকলে এখান থেকে বাদ দিতে পারেন।")
            .setPositiveButton("হ্যাঁ, বাদ দিন") { _, _ ->
                Thread {
                    val dao = FaceDatabase.getInstance(this).savedFaceDao()
                    runBlocking { dao.deleteByPath(path) }
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        Toast.makeText(this, "ছবি বাদ দেওয়া হয়েছে", Toast.LENGTH_SHORT).show()
                        loadPhotos()
                    }
                }.start()
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun showFullPhoto(path: String) {
        Thread {
            val options = BitmapFactory.Options().apply { inSampleSize = 2 }
            val bitmap = BitmapFactory.decodeFile(path, options)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (bitmap == null) {
                    Toast.makeText(this, "ছবি খোলা যায়নি", Toast.LENGTH_SHORT).show()
                    return@post
                }

                val imageView = ImageView(this).apply {
                    setImageBitmap(bitmap)
                    adjustViewBounds = true
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setPadding(16, 16, 16, 16)
                }

                AlertDialog.Builder(this)
                    .setView(imageView)
                    .setPositiveButton("বন্ধ করুন", null)
                    .show()
            }
        }.start()
    }

    private inner class PhotoGridAdapter(private val photos: List<SavedFace>) : BaseAdapter() {
        override fun getCount(): Int = photos.size
        override fun getItem(position: Int): Any = photos[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val imageView = (convertView as? ImageView) ?: ImageView(this@PersonPhotosActivity).apply {
                layoutParams = ViewGroup.LayoutParams(300, 300)
                scaleType = ImageView.ScaleType.CENTER_CROP
                setPadding(6, 6, 6, 6)
            }

            val path = photos[position].imagePath
            imageView.tag = path

            val cached = bitmapCache[path]
            if (cached != null) {
                imageView.setImageBitmap(cached)
            } else {
                imageView.setImageResource(android.R.drawable.ic_menu_gallery)
                Thread {
                    val options = BitmapFactory.Options().apply { inSampleSize = 8 }
                    val bitmap = BitmapFactory.decodeFile(path, options)
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        bitmapCache[path] = bitmap
                        if (imageView.tag == path && bitmap != null) {
                            imageView.setImageBitmap(bitmap)
                        }
                    }
                }.start()
            }
            return imageView
        }
    }
}
