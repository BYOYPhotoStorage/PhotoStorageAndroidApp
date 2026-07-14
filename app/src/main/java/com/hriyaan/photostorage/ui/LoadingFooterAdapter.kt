package com.hriyaan.photostorage.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.hriyaan.photostorage.databinding.ItemLoadingFooterBinding

class LoadingFooterAdapter : RecyclerView.Adapter<LoadingFooterAdapter.VH>() {

    private var isVisible = false

    fun setVisible(visible: Boolean) {
        if (isVisible == visible) return
        isVisible = visible
        if (visible) notifyItemInserted(0) else notifyItemRemoved(0)
    }

    override fun getItemCount(): Int = if (isVisible) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemLoadingFooterBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
    }

    inner class VH(binding: ItemLoadingFooterBinding) : RecyclerView.ViewHolder(binding.root)
}
