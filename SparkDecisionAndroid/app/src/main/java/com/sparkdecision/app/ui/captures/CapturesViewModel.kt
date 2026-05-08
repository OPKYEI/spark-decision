package com.sparkdecision.app.ui.captures

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sparkdecision.app.data.AppDatabase
import com.sparkdecision.app.data.CapturedOffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CapturesViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = AppDatabase.get(app).capturedOfferDao()

    val captures: StateFlow<List<CapturedOffer>> = dao.observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun delete(offer: CapturedOffer) {
        viewModelScope.launch(Dispatchers.IO) { dao.delete(offer) }
    }

    fun clearAll() {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteAll() }
    }
}
