package com.example.demo.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** おつまみ・酒器の掲載フォーム。カテゴリは画面から送信できる2種類に限定する。 */
@Getter
@Setter
public class AdminPairingForm {
    @NotNull(message = "種類を選択してください")
    @Pattern(regexp = "SNACK|VESSEL", message = "種類を選択してください")
    private String category;

    @NotBlank(message = "名称を入力してください")
    @Size(max = 100, message = "名称は100文字以内で入力してください")
    private String name;

    @NotBlank(message = "紹介文を入力してください")
    @Size(max = 500, message = "紹介文は500文字以内で入力してください")
    private String description;

    @Size(max = 1000, message = "参考URLは1000文字以内で入力してください")
    private String referenceUrl;
}
