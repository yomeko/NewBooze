(() => {
const imageInput = document.getElementById('image');
const imagePreview = document.getElementById('image-preview');
let previewUrl;
imageInput.addEventListener('change', () => {
  if (previewUrl) URL.revokeObjectURL(previewUrl);
  const file = imageInput.files[0];
  imagePreview.hidden = !file;
  document.getElementById('image-placeholder').hidden = !!file;
  if (file) { previewUrl = URL.createObjectURL(file); imagePreview.src = previewUrl; }
  else { imagePreview.removeAttribute('src'); }
});
})();
