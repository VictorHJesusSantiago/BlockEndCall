package com.blockendcall.android.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.blockendcall.android.api.ApiClient;
import com.blockendcall.android.databinding.ActivityTermsBinding;
import com.blockendcall.android.model.ApiResponse;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class TermsActivity extends AppCompatActivity {

    private ActivityTermsBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityTermsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        setSupportActionBar(binding.toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);

        boolean requireAccept = getIntent().getBooleanExtra("REQUIRE_ACCEPT", false);
        if (requireAccept) {
            binding.btnAccept.setVisibility(View.VISIBLE);
            binding.btnAccept.setOnClickListener(v -> acceptTerms());
        }
    }

    @Override public boolean onSupportNavigateUp() { onBackPressed(); return true; }

    private void acceptTerms() {
        ApiClient.getInstance(this).getApi().acceptTerms(java.util.Map.of("accepted", true))
                .enqueue(new Callback<ApiResponse<Void>>() {
            @Override
            public void onResponse(Call<ApiResponse<Void>> call, Response<ApiResponse<Void>> response) {
                if (response.isSuccessful() && response.body() != null && response.body().isSuccess()) {
                    Toast.makeText(TermsActivity.this, "Termos aceitos!", Toast.LENGTH_SHORT).show();
                    finish();
                } else {
                    Toast.makeText(TermsActivity.this, "Nao foi possivel registrar o aceite", Toast.LENGTH_SHORT).show();
                }
            }
            @Override
            public void onFailure(Call<ApiResponse<Void>> call, Throwable t) {
                Toast.makeText(TermsActivity.this, "Falha de conexao com o servidor", Toast.LENGTH_SHORT).show();
            }
        });
    }
}
